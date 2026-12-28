package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.AvaliadorIaService;
import com.freelasatende.service.interfaceServico.MensagemClienteGuardService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Optional;

import static com.freelasatende.service.impl.AutoAtendimentoTextHelper.anexarObservacao;
import static com.freelasatende.service.impl.AutoAtendimentoTextHelper.safeComentario;

/** Reescrita e ensino sobre uma acao que ainda espera aprovacao: nada aqui envia ao cliente. */
@Slf4j
@RequiredArgsConstructor
class AutoAtendimentoRascunhoEditor {

    private final AcaoPendenteRepository acaoPendenteRepository;
    private final ObjectMapper objectMapper;
    private final AvaliadorIaService avaliadorIaService;
    private final MensagemClienteGuardService mensagemClienteGuardService;
    private final AutoAtendimentoAprendizadoHelper aprendizadoHelper;
    private final AutoAtendimentoFeedbackHandler.Hooks hooks;

    String reescreverAcao(Long acaoId, String novoTexto, String comentario) {
        return reescrever(acaoId, novoTexto, comentario, null).mensagem();
    }

    private Reescrita reescrever(Long acaoId, String novoTexto, String comentario, String baseIa) {
        Optional<AcaoPendente> optional = acaoPendenteRepository.findById(acaoId);
        if (optional.isEmpty()) {
            return Reescrita.recusada("Ação pendente não encontrada: " + acaoId);
        }

        AcaoPendente acao = optional.get();
        if (acao.getStatus() != StatusAcaoPendente.PENDENTE) {
            return Reescrita.recusada("Ação " + acaoId + " não pode ser reescrita porque está com status " + acao.getStatus());
        }
        if (acao.getTipo() == TipoAcaoPendente.CANCELAR_PROPOSTA) {
            return Reescrita.recusada("Cancelamento não possui mensagem ao cliente para reescrever.");
        }
        if (novoTexto == null || novoTexto.isBlank()) {
            return Reescrita.recusada("Novo texto vazio. Nada foi alterado.");
        }
        if (comentario == null || comentario.isBlank()) {
            return Reescrita.recusada("Feedback obrigatório: informe o motivo da reescrita para ensinar o sistema.");
        }

        String textoNormalizado = novoTexto.trim();
        String payloadAtual = baseIa != null ? baseIa : GravacaoAcaoPendente.payloadAtual(acaoPendenteRepository, acao);
        String textoOriginal = AutoAtendimentoPayloadHelper.extrairMensagemPayloadSeguro(objectMapper, payloadAtual);
        MensagemClienteGuardService.ContextoMensagemCliente contexto =
            new MensagemClienteGuardService.ContextoMensagemCliente(
                acao.getPlataforma(),
                acao.getProjetoId(),
                acao.getConversaId(),
                acao.getTipo(),
                true
            );
        MensagemClienteGuardService.ValidacaoRascunho validacao =
            mensagemClienteGuardService.validarRascunho(contexto, textoNormalizado);

        if (!validacao.permitido()) {
            mensagemClienteGuardService.registrarRascunho(contexto, textoNormalizado, validacao);
            String motivo = validacao.motivo() != null ? validacao.motivo() : validacao.resultado().name();
            registrarInteracao(acao, TipoInteracao.MENSAGEM_ERRO,
                "Reescrita bloqueada pelo guardião: " + motivo);
            return Reescrita.recusada("Rascunho bloqueado pelo guardião: " + motivo);
        }

        try {
            boolean gravada = GravacaoAcaoPendente.rascunho(
                acaoPendenteRepository,
                acao,
                payloadAtual,
                AutoAtendimentoPayloadHelper.atualizarMensagemPayload(objectMapper, payloadAtual, textoNormalizado),
                anexarObservacao(acao.getObservacaoUsuario(), safeComentario(comentario))
            );
            if (!gravada) {
                return Reescrita.recusada("Ação " + acaoId + " já foi tratada enquanto a mensagem era reescrita. Nada foi alterado.");
            }
            // So agora o texto novo vale: o registro do rascunho anterior sai junto com ele.
            hooks.descartarRascunhosPendentes(acao);
            mensagemClienteGuardService.registrarRascunho(contexto, textoNormalizado, validacao);
            StatusAcaoPendente statusAgora = acaoPendenteRepository.buscarStatus(acaoId);
            if (statusAgora == StatusAcaoPendente.REJEITADA || statusAgora == StatusAcaoPendente.ERRO) {
                // Encerrada neste intervalo: o registro recem-criado barraria toda resposta nova na conversa.
                hooks.descartarRascunhosPendentes(acao);
                return Reescrita.recusada("Ação " + acaoId + " foi encerrada enquanto a mensagem era reescrita.");
            }
            aprendizadoHelper.registrarAprendizadoDetalhado(
                acao,
                true,
                comentario,
                textoOriginal,
                textoNormalizado,
                "REESCRITA"
            );
            registrarInteracao(acao, TipoInteracao.REAVALIACAO_SOLICITADA,
                "Ação pendente reescrita manualmente e mantida para aprovação");
            return new Reescrita(true, "Mensagem reescrita com segurança. A ação continua pendente para aprovação.");
        } catch (Exception e) {
            log.error("Erro ao reescrever ação {}: {}", acaoId, e.getMessage(), e);
            registrarInteracao(acao, TipoInteracao.ERRO_SISTEMA,
                "Erro ao reescrever ação pendente: " + e.getMessage());
            return Reescrita.recusada("Erro ao reescrever ação: " + e.getMessage());
        }
    }

    String registrarContextoEnsino(Long acaoId, String orientacaoUsuario) {
        Optional<AcaoPendente> optional = acaoPendenteRepository.findById(acaoId);
        if (optional.isEmpty()) {
            return "Ação pendente não encontrada: " + acaoId;
        }

        AcaoPendente acao = optional.get();
        if (acao.getStatus() != StatusAcaoPendente.PENDENTE) {
            return "Ação " + acaoId + " não está pendente. Status atual: " + acao.getStatus();
        }
        if (orientacaoUsuario == null || orientacaoUsuario.isBlank()) {
            return "Me mande uma orientação em texto para eu aprender o contexto dessa ação.";
        }
        if (acao.getTipo() == TipoAcaoPendente.CANCELAR_PROPOSTA) {
            return "Cancelamento não usa conversa de ensino. Recuse ou aprove manualmente com motivo.";
        }

        String orientacao = orientacaoUsuario.trim();
        String textoAtual = AutoAtendimentoPayloadHelper.extrairMensagemPayloadSeguro(objectMapper, acao.getPayloadJson());
        if (!salvarNotaEnsino(acao, orientacao)) {
            return "Ação " + acaoId + " já foi tratada. O contexto não foi salvo nela.";
        }
        String contexto = montarContextoAcaoParaIa(acao, orientacao);
        String baseIa = acao.getPayloadJson();
        String sugestao;
        try {
            sugestao = avaliadorIaService.reescreverRascunhoComOrientacao(contexto, textoAtual, orientacao);
        } catch (RuntimeException e) {
            aprenderSemReescrita(acao, orientacao, textoAtual);
            registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
                "Contexto de ensino salvo, mas IA nao reescreveu a mensagem: " + safeComentario(e.getMessage()));
            if (textoAtual.isBlank()) {
                return "Contexto salvo na ação " + acaoId
                    + ". A IA não gerou um novo rascunho válido agora e nada foi enviado ao cliente."
                    + "\nMotivo: " + safeComentario(e.getMessage());
            }
            return "Contexto salvo na ação " + acaoId
                + ". A IA não gerou uma reescrita válida agora. A mensagem atual foi mantida e nada foi enviado ao cliente."
                + "\nMotivo: " + safeComentario(e.getMessage());
        }

        if (sugestao == null || sugestao.isBlank() || sugestao.trim().equals(textoAtual.trim())) {
            aprenderSemReescrita(acao, orientacao, textoAtual);
            registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
                "Contexto de ensino salvo sem alterar mensagem: " + safeComentario(orientacao));
            return "Contexto salvo na ação " + acaoId + ". Mantive a mensagem atual porque a IA não encontrou uma reescrita melhor com segurança.";
        }

        Reescrita reescrita = reescrever(acaoId, sugestao.trim(), "Orientação de ensino: " + orientacao, baseIa);
        if (!reescrita.aplicada()) {
            aprenderSemReescrita(acao, orientacao, textoAtual);
            registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
                "Contexto de ensino salvo, mas a reescrita da IA nao foi aplicada: " + safeComentario(reescrita.mensagem()));
            return "Contexto salvo na ação " + acaoId
                + ", mas a reescrita da IA não foi aplicada. Nada foi enviado ao cliente.\n\n" + reescrita.mensagem();
        }
        registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
            "Contexto de ensino aplicado a mensagem: " + safeComentario(orientacao));
        String acaoRealizada = textoAtual.isBlank() ? "novo rascunho criado" : "mensagem atualizada";
        return "Contexto salvo e " + acaoRealizada + " na ação " + acaoId + ". Nada foi enviado ao cliente.\n\n"
            + reescrita.mensagem() + "\n\nNova mensagem:\n" + sugestao.trim();
    }

    /** A orientacao digitada vale mesmo quando a IA nao consegue refazer o texto. */
    private void aprenderSemReescrita(AcaoPendente acao, String orientacao, String textoAtual) {
        if (OrientacaoUsuario.livre(orientacao).isPresent()) {
            aprendizadoHelper.registrarAprendizadoDetalhado(acao, true, orientacao, textoAtual, null, "REESCRITA");
        }
    }

    /** A regra sugerida pela IA nao e palavra do dono; resposta curta leva a pergunta junto. */
    private static String palavrasDoDono(String regraConfirmada, String sugeridaPelaIa, String pergunta, String resposta) {
        // O painel devolve a sugestao preenchida; so vale como regra do dono se ele a editou.
        if (regraConfirmada != null && !regraConfirmada.isBlank()
            && !regraConfirmada.trim().equals(sugeridaPelaIa.trim())) {
            return regraConfirmada.trim();
        }
        return resposta.length() >= 15 ? resposta : "Sobre \"" + pergunta + "\": " + resposta;
    }

    String responderDuvidaIa(Long acaoId, String respostaUsuario, String regraConfirmada) {
        Optional<AcaoPendente> optional = acaoPendenteRepository.findById(acaoId);
        if (optional.isEmpty()) {
            return "Ação pendente não encontrada: " + acaoId;
        }

        AcaoPendente acao = optional.get();
        if (acao.getStatus() != StatusAcaoPendente.PENDENTE) {
            return "Ação " + acaoId + " não está pendente. Status atual: " + acao.getStatus();
        }
        if (respostaUsuario == null || respostaUsuario.isBlank()) {
            return "Responda a dúvida da IA antes de reprocessar a ação.";
        }
        if (acao.getTipo() == TipoAcaoPendente.CANCELAR_PROPOSTA) {
            return "Cancelamento não usa resposta de dúvida da IA. Aprove ou recuse manualmente com motivo.";
        }

        JsonNode payload = AutoAtendimentoPayloadHelper.lerPayloadSeguro(objectMapper, acao.getPayloadJson());
        String pergunta = payload.path("perguntaParaUsuario").asText("Pergunta da IA");
        String regra = regraConfirmada != null && !regraConfirmada.isBlank()
            ? regraConfirmada.trim()
            : payload.path("regraAprendizadoSugerida").asText("");
        String resposta = respostaUsuario.trim();
        String textoAtual = AutoAtendimentoPayloadHelper.extrairMensagemPayloadSeguro(objectMapper, acao.getPayloadJson());
        // Cards antigos podem conter um trecho truncado do aviso na pergunta.
        if (ContatoLiberadoDetector.omitirParaIa(payload.path("mensagemGatilhoTexto").asText(""))) {
            pergunta = "Pergunta da IA sobre contato liberado";
        }
        String orientacao = "Resposta a duvida da IA: " + pergunta
            + "\nResposta do usuario: " + resposta
            + (regra.isBlank() ? "" : "\nRegra confirmada: " + regra);

        if (!salvarRespostaDuvidaIa(acao, pergunta, resposta, regra)) {
            return "Ação " + acaoId + " já foi tratada. A resposta não foi salva nela.";
        }
        aprendizadoHelper.registrarAprendizadoDetalhado(
            acao,
            true,
            palavrasDoDono(regraConfirmada, payload.path("regraAprendizadoSugerida").asText(""), pergunta, resposta),
            textoAtual,
            null,
            "RESPOSTA_DUVIDA_DONO"
        );

        if (textoAtual.isBlank()) {
            registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
                "Resposta de duvida da IA salva sem mensagem para reescrever: " + safeComentario(resposta));
            return "Resposta da IA salva na ação " + acaoId + ", mas não há mensagem ao cliente para reprocessar.";
        }

        String contexto = montarContextoAcaoParaIa(acao, orientacao);
        String baseIa = acao.getPayloadJson();
        String sugestao;
        try {
            sugestao = avaliadorIaService.reescreverRascunhoComOrientacao(contexto, textoAtual, orientacao);
        } catch (RuntimeException e) {
            registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
                "Resposta de duvida da IA salva, mas IA nao reescreveu a mensagem: " + safeComentario(e.getMessage()));
            return "Resposta salva e aprendizado registrado. A IA não gerou uma reescrita válida agora. A mensagem atual foi mantida e nada foi enviado ao cliente."
                + "\nMotivo: " + safeComentario(e.getMessage());
        }
        if (sugestao == null || sugestao.isBlank() || sugestao.trim().equals(textoAtual.trim())) {
            registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
                "Resposta de duvida da IA salva sem alterar mensagem: " + safeComentario(resposta));
            return "Resposta salva e aprendizado registrado. Mantive a mensagem atual porque a IA não encontrou melhoria segura.";
        }

        Reescrita reescrita = reescrever(acaoId, sugestao.trim(), "Resposta duvida IA: " + resposta, baseIa);
        if (!reescrita.aplicada()) {
            registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
                "Resposta de duvida da IA salva, mas a reescrita nao foi aplicada: " + safeComentario(reescrita.mensagem()));
            return "Resposta salva e aprendizado registrado, mas a reescrita da IA não foi aplicada. Nada foi enviado ao cliente.\n\n"
                + reescrita.mensagem();
        }
        registrarInteracao(acao, TipoInteracao.FEEDBACK_USUARIO,
            "Resposta de duvida da IA aplicada a mensagem: " + safeComentario(resposta));
        return "Resposta salva, aprendizado registrado e mensagem reprocessada. Nada foi enviado ao cliente.\n\n"
            + reescrita.mensagem() + "\n\nNova mensagem:\n" + sugestao.trim();
    }

    private void registrarInteracao(AcaoPendente acao, TipoInteracao tipo, String conteudo) {
        hooks.registrarInteracao(acao, tipo, conteudo);
    }

    private boolean salvarNotaEnsino(AcaoPendente acao, String orientacao) {
        String lido = acao.getPayloadJson();
        String payload = lido;
        try {
            payload = AutoAtendimentoPayloadHelper.anexarNotaEnsinoPayload(objectMapper, payload, orientacao);
        } catch (Exception e) {
            log.warn("Nao foi possivel anexar nota de ensino ao payload da acao {}: {}", acao.getId(), e.getMessage());
        }
        return GravacaoAcaoPendente.rascunho(acaoPendenteRepository, acao, lido, payload,
            anexarObservacao(acao.getObservacaoUsuario(), "Ensino: " + safeComentario(orientacao)));
    }

    private boolean salvarRespostaDuvidaIa(AcaoPendente acao, String pergunta, String resposta, String regra) {
        String lido = acao.getPayloadJson();
        String payload = lido;
        try {
            payload = AutoAtendimentoPayloadHelper.anexarRespostaDuvidaIaPayload(
                objectMapper, payload, pergunta, resposta, regra);
        } catch (Exception e) {
            log.warn("Nao foi possivel anexar resposta de duvida da IA ao payload da acao {}: {}", acao.getId(), e.getMessage());
        }
        String resumo = "Duvida IA: " + safeComentario(pergunta) + " | Resposta: " + safeComentario(resposta);
        return GravacaoAcaoPendente.rascunho(acaoPendenteRepository, acao, lido, payload,
            anexarObservacao(acao.getObservacaoUsuario(), resumo));
    }

    private String montarContextoAcaoParaIa(AcaoPendente acao, String orientacao) {
        JsonNode payload = AutoAtendimentoPayloadHelper.lerPayloadSeguro(objectMapper, acao.getPayloadJson());
        return ContextoAcaoIaFormatter.montar(acao, payload, orientacao);
    }

    /** Se a reescrita entrou na acao e a resposta para o operador. */
    private record Reescrita(boolean aplicada, String mensagem) {

        static Reescrita recusada(String motivo) {
            return new Reescrita(false, motivo);
        }
    }
}
