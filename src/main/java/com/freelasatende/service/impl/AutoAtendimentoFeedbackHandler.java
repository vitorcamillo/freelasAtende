package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.dto.PoliticaOperacionalResultadoDTO;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.AvaliadorIaService;
import com.freelasatende.service.interfaceServico.MensagemClienteGuardService;
import com.freelasatende.util.RedatorSegredos;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.Optional;

import static com.freelasatende.service.impl.AutoAtendimentoTextHelper.anexarObservacao;
import static com.freelasatende.service.impl.AutoAtendimentoTextHelper.safeComentario;
import static com.freelasatende.service.impl.GravacaoAcaoPendente.aposEnvio;

@Slf4j
class AutoAtendimentoFeedbackHandler {

    private final AcaoPendenteRepository acaoPendenteRepository;
    private final ObjectMapper objectMapper;
    private final OperationalSafetyPolicy operationalSafetyPolicy;
    private final MensagemClienteGuardService mensagemClienteGuardService;
    private final AutoAtendimentoAprendizadoHelper aprendizadoHelper;
    private final Hooks hooks;
    private final AutoAtendimentoRascunhoEditor rascunhoEditor;
    private final boolean realWriteEnabled;
    private final boolean realWriteSimulateEnabled;

    AutoAtendimentoFeedbackHandler(
        AcaoPendenteRepository acaoPendenteRepository,
        ObjectMapper objectMapper,
        AvaliadorIaService avaliadorIaService,
        OperationalSafetyPolicy operationalSafetyPolicy,
        MensagemClienteGuardService mensagemClienteGuardService,
        AutoAtendimentoAprendizadoHelper aprendizadoHelper,
        Hooks hooks,
        boolean realWriteEnabled,
        boolean realWriteSimulateEnabled
    ) {
        this.acaoPendenteRepository = acaoPendenteRepository;
        this.objectMapper = objectMapper;
        this.operationalSafetyPolicy = operationalSafetyPolicy;
        this.mensagemClienteGuardService = mensagemClienteGuardService;
        this.aprendizadoHelper = aprendizadoHelper;
        this.hooks = hooks;
        this.rascunhoEditor = new AutoAtendimentoRascunhoEditor(acaoPendenteRepository, objectMapper,
            avaliadorIaService, mensagemClienteGuardService, aprendizadoHelper, hooks);
        this.realWriteEnabled = realWriteEnabled;
        this.realWriteSimulateEnabled = realWriteSimulateEnabled;
    }

    String processarFeedback(Long acaoId, boolean aprovado, String comentario) {
        Optional<AcaoPendente> optional = acaoPendenteRepository.findById(acaoId);
        if (optional.isEmpty()) {
            return "❌ Ação pendente não encontrada: " + acaoId;
        }

        AcaoPendente acao = optional.get();
        if (acao.getStatus() != StatusAcaoPendente.PENDENTE) {
            return "⚠️ Ação " + acaoId + " já foi tratada com status " + acao.getStatus();
        }
        if (comentario == null || comentario.isBlank()) {
            return "⚠️ Feedback obrigatório: escolha ou informe um motivo antes de tratar a ação " + acaoId + ".";
        }

        String mensagemPayload = AutoAtendimentoPayloadHelper.extrairMensagemPayloadSeguro(objectMapper, acao.getPayloadJson());
        if (aprovado && mensagemPayload.isBlank() && acao.getTipo() != TipoAcaoPendente.CANCELAR_PROPOSTA) {
            registrarInteracao(acao, TipoInteracao.MENSAGEM_ERRO,
                "Aprovação bloqueada porque a ação não possui texto ao cliente");
            GravacaoAcaoPendente.rascunho(
                acaoPendenteRepository,
                acao,
                acao.getPayloadJson(),
                acao.getPayloadJson(),
                anexarObservacao(acao.getObservacaoUsuario(), "Aprovação bloqueada: reescreva ou ensine antes de enviar.")
            );
            return "🛑 Ação " + acaoId + " não possui texto para enviar. Reescreva ou ensine a resposta antes de aprovar.";
        }

        // Reivindica a acao no banco ANTES de alterar a entidade: com Open EntityManager in
        // View ela segue gerenciada, e um flush de uma requisicao concorrente que perdeu a
        // disputa regravaria PENDENTE por cima de APROVADA/EXECUTADA (sem @Version). Quem
        // recebe 0 linhas nao toca na entidade e nao envia nada.
        StatusAcaoPendente destino = aprovado ? StatusAcaoPendente.APROVADA : StatusAcaoPendente.REJEITADA;
        // A data entra no mesmo UPDATE: a regra antispam conta APROVADA recente como envio em curso.
        LocalDateTime reivindicadaEm = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (acaoPendenteRepository.transicaoAtomicaDeStatus(
                acao.getId(), StatusAcaoPendente.PENDENTE, destino, reivindicadaEm) == 0) {
            return recusaAcaoJaProcessada(acaoId);
        }
        acao.setStatus(destino);
        acao.setObservacaoUsuario(comentario);
        acao.setDataAtualizacao(reivindicadaEm);

        if (!aprovado) {
            acaoPendenteRepository.save(acao);
            hooks.descartarRascunhosPendentes(acao);
            aprendizadoHelper.registrarFeedbackAprendizado(
                acao,
                false,
                comentario,
                mensagemPayload
            );
            registrarInteracao(acao, TipoInteracao.REJEICAO_USUARIO,
                "Ação rejeitada pelo usuário: " + safeComentario(comentario));
            return "🛑 Ação " + acaoId + " rejeitada. Nada será enviado.";
        }

        // Revalida o texto REAL que vai sair (o payload pode ter sido alterado depois
        // que o rascunho foi criado). O guardiao reexecuta as regras de tom, risco de
        // plataforma, spam e duplicidade; o resultado real entra na politica — antes,
        // a aprovacao usava status "PENDENTE" cego e conteudo inseguro podia passar.
        PoliticaOperacionalResultadoDTO politica;
        try {
            politica = revalidarParaAprovacao(acao, comentario, mensagemPayload);
        } catch (RuntimeException e) {
            // Falha antes do envio: esta requisicao detem a reivindicacao e devolve a acao
            // para PENDENTE, senao ela ficaria APROVADA sem envio e sem nova tentativa.
            GravacaoAcaoPendente.devolver(acaoPendenteRepository, acao);
            throw e;
        }
        if (!politica.isPermitido()) {
            registrarInteracao(acao, TipoInteracao.MENSAGEM_ERRO,
                "Aprovação bloqueada pela política operacional: " + politica.getMotivo());
            // Esta requisicao detem a reivindicacao: devolve a acao para a fila.
            acao.setObservacaoUsuario(comentario);
            GravacaoAcaoPendente.devolver(acaoPendenteRepository, acao);
            return "🛑 Ação bloqueada pelas 3 regras: " + politica.getMotivo();
        }

        if (!operationalSafetyPolicy.clientWritePathEnabled(realWriteEnabled, realWriteSimulateEnabled)) {
            registrarInteracao(acao, TipoInteracao.MENSAGEM_ERRO,
                operationalSafetyPolicy.writeDisabledOperatorMessage());
            GravacaoAcaoPendente.devolver(acaoPendenteRepository, acao);
            return operationalSafetyPolicy.writeDisabledUserMessage();
        }

        try {
            hooks.executarAcao(acao);
        } catch (Exception e) {
            return encerrarExecucaoComFalha(acao, e);
        }
        return concluirExecucao(acao, comentario);
    }

    /** A mensagem ja saiu: daqui em diante uma falha de gravacao so vai para o log, nunca vira "nao enviado". */
    private String concluirExecucao(AcaoPendente acao, String comentario) {
        aposEnvio(acao, "marcar como executada", () -> {
            acao.setStatus(StatusAcaoPendente.EXECUTADA);
            acao.setDataAtualizacao(LocalDateTime.now());
            acaoPendenteRepository.save(acao);
        });
        aposEnvio(acao, "registrar aprendizado", () -> aprendizadoHelper.registrarFeedbackAprendizado(
            acao,
            true,
            comentario,
            AutoAtendimentoPayloadHelper.extrairMensagemPayloadSeguro(objectMapper, acao.getPayloadJson())
        ));
        aposEnvio(acao, "registrar interacao", () -> registrarInteracao(acao, TipoInteracao.APROVACAO_USUARIO,
            realWriteEnabled ? "Ação aprovada pelo usuário e executada" : "Ação aprovada pelo usuário e simulada sem envio real"));
        if (!realWriteEnabled && realWriteSimulateEnabled) {
            return "✅ Ação " + acao.getId() + " simulada com sucesso. Nenhum envio real foi feito.";
        }
        return "✅ Ação " + acao.getId() + " executada com sucesso.";
    }

    private String encerrarExecucaoComFalha(AcaoPendente acao, Exception e) {
        Long acaoId = acao.getId();
        String motivo = RedatorSegredos.mensagemSegura(e);
        boolean incerto = FalhaDeEnvio.incerto(e);
        boolean recuperavel = FalhaDeEnvio.recuperavel(e);
        boolean manterPendente = recuperavel && !abordagemInicialAutomatica(acao);
        acao.setObservacaoUsuario(anexarObservacao(acao.getObservacaoUsuario(),
            (incerto ? FalhaDeEnvio.CONFERIR_ANTES_DE_REENVIAR + " " : "Falha ao executar: ") + safeComentario(motivo)));
        if (manterPendente) {
            GravacaoAcaoPendente.devolver(acaoPendenteRepository, acao);
        } else {
            acao.setStatus(StatusAcaoPendente.ERRO);
            acao.setDataAtualizacao(LocalDateTime.now());
            acaoPendenteRepository.save(acao);
            // O rascunho PENDENTE de uma acao encerrada barraria toda resposta nova nesta conversa.
            hooks.descartarRascunhosPendentes(acao);
        }
        registrarInteracao(acao, TipoInteracao.ERRO_SISTEMA,
            (incerto ? "Envio sem confirmacao ao executar ação pendente: " : "Erro ao executar ação pendente: ") + motivo);
        if (manterPendente) {
            log.warn("Ação pendente {} falhou antes de confirmar envio e continua pendente: {}", acaoId, motivo);
            return "❌ Ação " + acaoId + " falhou antes de enviar e continua pendente: " + motivo;
        }
        if (incerto) {
            log.error("Ação pendente {} ficou sem confirmacao de envio e nao volta para a fila: {}", acaoId, motivo);
            return "⚠️ Ação " + acaoId + ": a plataforma não confirmou o envio e a mensagem pode ter chegado ao cliente. "
                + "Confira a conversa antes de reenviar. Motivo: " + motivo;
        }
        if (recuperavel) {
            log.warn("Ação pendente {} de abordagem inicial automatica falhou antes do envio e foi encerrada sem voltar para pendencias: {}",
                acaoId, motivo);
            return "❌ Ação " + acaoId + " falhou antes de enviar e foi encerrada sem voltar para pendências: " + motivo;
        }
        log.error("Erro ao executar ação pendente {}: {}", acaoId, motivo, e);
        return "❌ Ação " + acaoId + " aprovada, mas falhou ao executar: " + motivo;
    }

    private PoliticaOperacionalResultadoDTO revalidarParaAprovacao(
            AcaoPendente acao, String comentario, String mensagemPayload) {
        MensagemClienteGuardService.ContextoMensagemCliente contextoRevalidacao =
            new MensagemClienteGuardService.ContextoMensagemCliente(
                acao.getPlataforma(),
                acao.getProjetoId(),
                acao.getConversaId(),
                acao.getTipo(),
                true
            );
        MensagemClienteGuardService.ValidacaoRascunho revalidacao =
            mensagemClienteGuardService.validarRascunho(contextoRevalidacao, mensagemPayload);
        return aprendizadoHelper.avaliarPoliticaParaAprovacao(
            acao,
            comentario,
            mensagemPayload,
            revalidacao.resultado().name(),
            revalidacao.motivo()
        );
    }

    private String recusaAcaoJaProcessada(Long acaoId) {
        String statusAtual = acaoPendenteRepository.findById(acaoId)
            .map(acao -> acao.getStatus().name())
            .orElse("REMOVIDA");
        return "⚠️ Ação " + acaoId + " já foi tratada com status " + statusAtual;
    }

    private boolean abordagemInicialAutomatica(AcaoPendente acao) {
        return acao != null
            && acao.getTipo() == TipoAcaoPendente.ENVIAR_PERGUNTA
            && acao.getResumo() != null
            && acao.getResumo().startsWith("Abordagem inicial automatica | ");
    }

    String reescreverAcao(Long acaoId, String novoTexto, String comentario) {
        return rascunhoEditor.reescreverAcao(acaoId, novoTexto, comentario);
    }

    String registrarContextoEnsino(Long acaoId, String orientacaoUsuario) {
        return rascunhoEditor.registrarContextoEnsino(acaoId, orientacaoUsuario);
    }

    String responderDuvidaIa(Long acaoId, String respostaUsuario, String regraConfirmada) {
        return rascunhoEditor.responderDuvidaIa(acaoId, respostaUsuario, regraConfirmada);
    }

    private void registrarInteracao(AcaoPendente acao, TipoInteracao tipo, String conteudo) {
        hooks.registrarInteracao(acao, tipo, conteudo);
    }

    interface Hooks {
        void executarAcao(AcaoPendente acao) throws Exception;

        void registrarInteracao(AcaoPendente acao, TipoInteracao tipo, String conteudo);

        void descartarRascunhosPendentes(AcaoPendente acao);
    }
}
