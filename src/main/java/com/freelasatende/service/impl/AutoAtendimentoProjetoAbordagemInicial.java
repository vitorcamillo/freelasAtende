package com.freelasatende.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.StatusProjeto;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.ProjetoRepository;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.util.RedatorSegredos;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDateTime;
import java.util.List;

import static com.freelasatende.service.impl.GravacaoAcaoPendente.aposEnvio;

@Slf4j
class AutoAtendimentoProjetoAbordagemInicial {

    /** Recusa pelo limite diario local: recuperavel, o projeto volta a ser tentado depois do reset. */
    static final String OBSERVACAO_LIMITE_LOCAL = AbordagemAdiada.LIMITE_LOCAL;

    private static final String NAO_CRIAR_PENDENCIA =
        " Nao criar pendencia de aprovacao para abordagem inicial automatica.";

    private static final String RESUMO_ABORDAGEM_INICIAL_AUTOMATICA = "Abordagem inicial automatica | ";

    private final AcaoPendenteRepository acaoPendenteRepository;
    private final ProjetoRepository projetoRepository;
    private final OperationalSafetyPolicy operationalSafetyPolicy;
    private final MarketplaceAdapterRegistry marketplaceAdapterRegistry;
    private final GerenciadorConexoesService gerenciadorConexoes;
    private final AutoAtendimentoProjetoHandler.Hooks hooks;
    private final boolean realWriteEnabled;
    private final boolean realWriteSimulateEnabled;

    AutoAtendimentoProjetoAbordagemInicial(
        AcaoPendenteRepository acaoPendenteRepository,
        ProjetoRepository projetoRepository,
        OperationalSafetyPolicy operationalSafetyPolicy,
        MarketplaceAdapterRegistry marketplaceAdapterRegistry,
        GerenciadorConexoesService gerenciadorConexoes,
        AutoAtendimentoProjetoHandler.Hooks hooks,
        boolean realWriteEnabled,
        boolean realWriteSimulateEnabled
    ) {
        this.acaoPendenteRepository = acaoPendenteRepository;
        this.projetoRepository = projetoRepository;
        this.operationalSafetyPolicy = operationalSafetyPolicy;
        this.marketplaceAdapterRegistry = marketplaceAdapterRegistry;
        this.gerenciadorConexoes = gerenciadorConexoes;
        this.hooks = hooks;
        this.realWriteEnabled = realWriteEnabled;
        this.realWriteSimulateEnabled = realWriteSimulateEnabled;
    }

    boolean tentarEnviar(
        Projeto projeto,
        String payloadJson,
        String mensagemAbordagem,
        ModoSistema modo
    ) throws JsonProcessingException {
        boolean podeEnviarAutomatico = operationalSafetyPolicy.clientWritePathEnabled(realWriteEnabled, realWriteSimulateEnabled);
        if (!podeEnviarAutomatico) {
            return false;
        }

        PlataformaFreela plataforma = PlataformaProjetoHelper.plataformaOuPadrao(projeto);
        if (realWriteEnabled && limiteDeConexoesBloqueia(projeto, plataforma)) {
            // Em qualquer modo (ENSINAMENTO inclusive): sem conexao (limite diario local ou
            // circuito remoto) a abordagem inicial e adiada em silencio e volta depois do
            // reset; ela nunca vira pendencia de aprovacao humana.
            adiarPorLimiteLocal(projeto, AcaoPendente.builder()
                .plataforma(plataforma)
                .projetoId(projeto.getId())
                .tipo(TipoAcaoPendente.ENVIAR_PERGUNTA)
                .modoOrigem(modo)
                .tituloProjeto(projeto.getTitulo())
                .resumo(RESUMO_ABORDAGEM_INICIAL_AUTOMATICA + mensagemAbordagem)
                .payloadJson(payloadJson)
                .dataCriacao(LocalDateTime.now())
                .build());
            return true;
        }

        for (AcaoPendente pendente : buscarAcoesPerguntaPorStatus(plataforma, projeto.getId(), StatusAcaoPendente.PENDENTE)) {
            // So sai da fila o que segue PENDENTE: se o operador aprovou agora, a contagem de
            // envios aprovados logo abaixo impede a segunda mensagem.
            GravacaoAcaoPendente.encerrar(acaoPendenteRepository, pendente, StatusAcaoPendente.REJEITADA,
                "Mensagem pendente de abordagem inicial removida: primeira mensagem deve ser envio direto.");
        }

        if (existeAbordagemInicialAutomaticaComErroPermanente(plataforma, projeto.getId())) {
            log.info("Abordagem inicial do projeto {} nao retentada: falha permanente anterior registrada", projeto.getId());
            concluirProjeto(projeto);
            return true;
        }

        if (acaoPendenteRepository.countByPlataformaAndProjetoIdAndTipoAndStatusIn(
            plataforma,
            projeto.getId(),
            TipoAcaoPendente.ENVIAR_PERGUNTA,
            List.of(StatusAcaoPendente.APROVADA, StatusAcaoPendente.EXECUTADA)
        ) > 0) {
            log.info("Abordagem inicial do projeto {} nao reenviada: ja existe envio aprovado/executado", projeto.getId());
            concluirProjeto(projeto);
            return true;
        }

        AcaoPendente acao = AcaoPendente.builder()
            .plataforma(plataforma)
            .projetoId(projeto.getId())
            .tipo(TipoAcaoPendente.ENVIAR_PERGUNTA)
            .modoOrigem(modo)
            .tituloProjeto(projeto.getTitulo())
            .build();

        return executar(projeto, acao, payloadJson, mensagemAbordagem, modo);
    }

    private boolean executar(
        Projeto projeto,
        AcaoPendente acao,
        String payloadJson,
        String mensagemAbordagem,
        ModoSistema modo
    ) throws JsonProcessingException {
        LocalDateTime agora = LocalDateTime.now();
        if (acao.getDataCriacao() == null) {
            acao.setDataCriacao(agora);
        }
        acao.setPlataforma(PlataformaProjetoHelper.plataformaOuPadrao(projeto));
        acao.setProjetoId(projeto.getId());
        acao.setTipo(TipoAcaoPendente.ENVIAR_PERGUNTA);
        acao.setStatus(StatusAcaoPendente.APROVADA);
        acao.setModoOrigem(modo);
        acao.setTituloProjeto(projeto.getTitulo());
        acao.setResumo(RESUMO_ABORDAGEM_INICIAL_AUTOMATICA + mensagemAbordagem);
        acao.setPayloadJson(payloadJson);
        acao.setObservacaoUsuario("Envio automatico autorizado para abordagem inicial curta.");
        acao.setDataAtualizacao(agora);
        acao = acaoPendenteRepository.save(acao);

        try {
            hooks.executarAcao(acao);
        } catch (RuntimeException | JsonProcessingException e) {
            if (e instanceof DataIntegrityViolationException && ViolacaoProjetoUnico.ehDuplicado(e)) {
                // ACHADO-FA-CONC-02-1: outra execucao ja gravou este projeto;
                // decidido no processarProjeto, sem marcar acao/interacao de erro.
                throw (DataIntegrityViolationException) e;
            }
            if (LimiteDiarioLocalException.naCadeia(e)) {
                adiarPorLimiteLocal(projeto, acao);
                return true;
            }
            if (ReivindicacaoPerdidaException.naCadeia(e)) {
                // Outra instancia ficou com o projeto: nada foi enviado. A acao desta execucao
                // nao pode ficar como ERRO (bloquearia retentativas da abordagem).
                if (acao.getId() != null) {
                    acaoPendenteRepository.descartarAcaoDeExecucaoSemPosse(acao.getId(),
                        "Descartada: reivindicacao do projeto perdida para outra execucao.", LocalDateTime.now());
                }
                throw (RuntimeException) e;
            }
            if (falhaOperacional(e)) {
                registrarFalhaOperacionalSemPendencia(projeto, acao, modo, e);
                return true;
            }
            acao.setStatus(StatusAcaoPendente.ERRO);
            acao.setDataAtualizacao(LocalDateTime.now());
            acaoPendenteRepository.save(acao);
            hooks.registrarInteracao(projeto, TipoInteracao.ERRO_SISTEMA,
                "Falha ao enviar abordagem inicial automatica: " + e.getMessage(), modo);
            throw e;
        }
        concluirEnvio(projeto, acao, modo);
        return true;
    }

    /** O envio ja aconteceu: nenhum passo daqui em diante o transforma em falha nem libera outro envio. */
    private void concluirEnvio(Projeto projeto, AcaoPendente acao, ModoSistema modo) {
        // UPDATE direto, fora do fencing: mesmo que a posse do projeto se perca agora, a acao
        // precisa constar como enviada para a outra execucao nao repetir a mensagem.
        aposEnvio(acao, "marcar a acao como executada", () -> GravacaoAcaoPendente.transicao(
            acaoPendenteRepository, acao, StatusAcaoPendente.APROVADA, StatusAcaoPendente.EXECUTADA));
        aposEnvio(acao, "concluir o projeto", () -> concluirProjeto(projeto));
        aposEnvio(acao, "registrar o envio no historico", () -> hooks.registrarInteracao(projeto,
            TipoInteracao.DUVIDA_ENVIADA,
            realWriteEnabled
                ? "Abordagem inicial curta enviada automaticamente"
                : "Abordagem inicial curta simulada automaticamente",
            modo));
    }

    private void concluirProjeto(Projeto projeto) {
        projeto.setStatus(StatusProjeto.EM_ANALISE);
        projeto.setFoiProcessado(true);
        projeto.setDataProcessamento(LocalDateTime.now());
        projetoRepository.save(projeto);
    }

    /**
     * Limite diario local: nada foi enviado. Registra a acao automatica em ERRO com a
     * observacao recuperavel; o projeto NAO e marcado como processado e volta a ser
     * tentado depois da renovacao do contador (ver AbordagemAdiada).
     */
    private void adiarPorLimiteLocal(Projeto projeto, AcaoPendente acao) {
        acao.setStatus(StatusAcaoPendente.ERRO);
        acao.setObservacaoUsuario(OBSERVACAO_LIMITE_LOCAL);
        acao.setDataAtualizacao(LocalDateTime.now());
        acaoPendenteRepository.save(acao);
        log.info("Abordagem inicial do projeto {} adiada: limite diario local de conexoes", projeto.getId());
    }

    /** Falha de operacao da plataforma ou da rede: registra e segue, sem interromper o ciclo. */
    private boolean falhaOperacional(Throwable e) {
        return FalhaDeEnvio.incerto(e)
            || FalhaDeEnvio.nadaSaiu(e)
            || MarketplaceSessionFailure.isSessaoWorkanaInvalida(e)
            || MarketplaceSessionFailure.isSessao99FreelasInvalida(e)
            || MarketplaceSessionFailure.isFalhaTemporariaRede(e);
    }

    private void registrarFalhaOperacionalSemPendencia(
        Projeto projeto,
        AcaoPendente acao,
        ModoSistema modo,
        Throwable erro
    ) {
        // Circuito remoto: o marketplace recusou por limite de conexoes; marca o gerenciador
        // local para os proximos projetos DA PLATAFORMA seguirem o caminho de adiamento sem POST.
        if (FalhaDeEnvio.limiteRemoto(erro)) {
            gerenciadorConexoes.marcarLimiteRemotoExterno(PlataformaProjetoHelper.plataformaOuPadrao(projeto));
        }

        String motivoAdiamento = AbordagemAdiada.motivo(erro);
        acao.setStatus(StatusAcaoPendente.ERRO);
        acao.setObservacaoUsuario(motivoAdiamento != null ? motivoAdiamento : observacaoSemRetentativa(erro));
        acao.setDataAtualizacao(LocalDateTime.now());
        acaoPendenteRepository.save(acao);

        // Sessao expirada ou rede fora: nada saiu, entao o projeto fica aberto para nova tentativa.
        projeto.setStatus(StatusProjeto.EM_ANALISE);
        projeto.setFoiProcessado(motivoAdiamento == null);
        projeto.setDataProcessamento(LocalDateTime.now());
        projetoRepository.save(projeto);

        Throwable raiz = causaRaiz(erro);
        String mensagemRaiz = RedatorSegredos.mensagemSegura(raiz);
        hooks.registrarInteracao(projeto, TipoInteracao.MENSAGEM_ERRO,
            (envioSemConfirmacao(erro)
                ? "Abordagem inicial automatica sem confirmacao da plataforma: "
                : "Abordagem inicial automatica nao enviada: falha operacional antes do envio ao cliente: ")
                + mensagemRaiz, modo);
        log.warn(
            "Abordagem inicial automatica sem envio confirmado: projeto={} plataforma={} acao={} novaTentativa={} erro={} causaRaiz={}: {}",
            projeto.getId(),
            PlataformaProjetoHelper.plataformaOuPadrao(projeto).key(),
            acao.getId(),
            motivoAdiamento != null,
            erro.getClass().getSimpleName(),
            raiz.getClass().getSimpleName(),
            mensagemRaiz
        );
        log.debug("Stacktrace da falha operacional de abordagem inicial automatica do projeto {}", projeto.getId(), erro);
    }

    private String observacaoSemRetentativa(Throwable erro) {
        if (FalhaDeEnvio.limiteRemoto(erro)) {
            return "Envio automatico nao executado por limite semanal de conexoes do Workana. "
                + "Nao retentar automaticamente este projeto para nao gastar conexoes quando o limite renovar.";
        }
        if (envioSemConfirmacao(erro)) {
            return FalhaDeEnvio.CONFERIR_ANTES_DE_REENVIAR + NAO_CRIAR_PENDENCIA;
        }
        return "Envio automatico nao executado: a plataforma nao aceita mensagem neste projeto." + NAO_CRIAR_PENDENCIA;
    }

    /** Resposta perdida ou HTTP 5xx: o pedido pode ter sido processado, entao nada de repetir sozinho. */
    private static boolean envioSemConfirmacao(Throwable erro) {
        return !FalhaDeEnvio.nadaSaiu(erro)
            && !MarketplaceSessionFailure.isSessaoWorkanaInvalida(erro)
            && !MarketplaceSessionFailure.isSessao99FreelasInvalida(erro);
    }

    private List<AcaoPendente> buscarAcoesPerguntaPorStatus(
        PlataformaFreela plataforma,
        Long projetoId,
        StatusAcaoPendente status
    ) {
        List<AcaoPendente> acoes = acaoPendenteRepository.findByPlataformaAndProjetoIdAndTipoAndStatusOrderByDataCriacaoDesc(
            plataforma,
            projetoId,
            TipoAcaoPendente.ENVIAR_PERGUNTA,
            status
        );
        return acoes != null ? acoes : List.of();
    }

    private boolean existeAbordagemInicialAutomaticaComErroPermanente(PlataformaFreela plataforma, Long projetoId) {
        return buscarAcoesPerguntaPorStatus(plataforma, projetoId, StatusAcaoPendente.ERRO).stream()
            .anyMatch(acao -> abordagemInicialAutomatica(acao) && !AbordagemAdiada.recuperavel(acao));
    }

    private boolean abordagemInicialAutomatica(AcaoPendente acao) {
        return acao != null
            && acao.getResumo() != null
            && acao.getResumo().startsWith(RESUMO_ABORDAGEM_INICIAL_AUTOMATICA);
    }

    private Throwable causaRaiz(Throwable erro) {
        Throwable atual = erro;
        Throwable raiz = erro;
        while (atual != null) {
            raiz = atual;
            atual = atual.getCause();
        }
        return raiz != null ? raiz : erro;
    }

    private boolean consomeConexao(Projeto projeto) {
        return marketplaceAdapterRegistry.para(PlataformaProjetoHelper.plataformaOuPadrao(projeto))
            .capabilities()
            .conexoes();
    }

    /**
     * Circuito remoto por plataforma (ex.: limite semanal do Workana, que nao passa pelo
     * gate local de conexoes); o limite diario local continua valendo so para as
     * plataformas que consomem conexao.
     */
    private boolean limiteDeConexoesBloqueia(Projeto projeto, PlataformaFreela plataforma) {
        if (gerenciadorConexoes.limiteRemotoAtivo(plataforma)) {
            return true;
        }
        return consomeConexao(projeto) && !gerenciadorConexoes.temConexoesDisponiveis();
    }
}
