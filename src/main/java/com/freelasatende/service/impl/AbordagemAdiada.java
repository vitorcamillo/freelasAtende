package com.freelasatende.service.impl;

import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.ProjetoRepository;
import org.springframework.data.domain.PageRequest;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Primeiro contato que nao saiu por motivo passageiro: limite diario LOCAL de conexoes, sessao
 * da plataforma expirada ou rede fora antes do envio. A avaliacao ja registrou interacao
 * conclusiva (PROJETO_APROVADO) e o historico trataria o projeto como processado; aqui ele
 * volta a ser elegivel ate um envio ser aprovado ou executado.
 */
final class AbordagemAdiada {

    /** Recusa pelo limite diario local: o projeto volta a ser tentado depois do reset. */
    static final String LIMITE_LOCAL =
        "Limite diario local de conexoes atingido; projeto volta a ser tentado depois da renovacao do contador.";
    static final String SEM_SESSAO =
        "Envio automatico nao executado por falha de sessao/autorizacao do marketplace. "
            + "Nao criar pendencia de aprovacao para abordagem inicial automatica.";
    static final String SEM_REDE =
        "Envio automatico nao executado por falha de rede antes do envio. "
            + "Nao criar pendencia de aprovacao para abordagem inicial automatica.";

    /** Formas de primeiro contato: pergunta inicial ou, onde a plataforma so aceita proposta, a proposta. */
    static final List<TipoAcaoPendente> TIPOS =
        List.of(TipoAcaoPendente.ENVIAR_PERGUNTA, TipoAcaoPendente.ENVIAR_PROPOSTA);

    private static final String MARCA_SEM_SESSAO = "falha de sessao/autorizacao";
    /** Depois disso o projeto ja esfriou: nao vale abordar o cliente com atraso. */
    private static final Duration VALIDADE = Duration.ofDays(1);

    private static final int TENTATIVAS_SEM_CAUSA_CONHECIDA = 4;

    private AbordagemAdiada() {
    }

    /** Observacao que mantem o projeto elegivel, ou null quando a falha nao deve ser retentada sozinha. */
    static String motivo(Throwable erro) {
        if (LimiteDiarioLocalException.naCadeia(erro)) {
            return LIMITE_LOCAL;
        }
        if (FalhaDeEnvio.incerto(erro)) {
            return null;
        }
        if (FalhaDeEnvio.sessao(erro)
            || MarketplaceSessionFailure.isSessaoWorkanaInvalida(erro)
            || MarketplaceSessionFailure.isSessao99FreelasInvalida(erro)) {
            return SEM_SESSAO;
        }
        return FalhaDeEnvio.tipo(erro) == MarketplaceAdapterErrorType.FALHA_REDE ? SEM_REDE : null;
    }

    /**
     * A leitura da pagina ou o texto do lance falhou antes de existir acao. A avaliacao ja gravou uma interacao
     * conclusiva; sem este registro o projeto nunca mais seria tentado. Devolve true quando desistiu do projeto.
     */
    static boolean adiarLance(AcaoPendenteRepository repositorio, Projeto projeto, ModoSistema modo, RuntimeException erro) {
        if (ReivindicacaoPerdidaException.naCadeia(erro)
            || Lance99Service.JA_EXISTE.equals(erro.getMessage())) {
            return false;
        }
        String motivo = motivo(erro);
        boolean desistiu = false;
        if (motivo == null) {
            // Pagina sem formulario ou IA sem texto pode ser definitivo: cada nova tentativa custa uma avaliacao.
            desistiu = repositorio.countByPlataformaAndProjetoIdAndTipoAndStatusIn(
                PlataformaProjetoHelper.plataformaOuPadrao(projeto), projeto.getId(), TipoAcaoPendente.ENVIAR_PROPOSTA,
                List.of(StatusAcaoPendente.ERRO)) >= TENTATIVAS_SEM_CAUSA_CONHECIDA;
            motivo = !desistiu ? SEM_REDE
                : "Lance nao enviado depois de varias tentativas; projeto encerrado.";
        }
        LocalDateTime agora = LocalDateTime.now();
        repositorio.save(AcaoPendente.builder().plataforma(PlataformaProjetoHelper.plataformaOuPadrao(projeto))
            .projetoId(projeto.getId()).tituloProjeto(projeto.getTitulo()).tipo(TipoAcaoPendente.ENVIAR_PROPOSTA)
            .status(StatusAcaoPendente.ERRO).modoOrigem(modo).resumo("Lance adiado antes do envio").payloadJson("{}")
            .observacaoUsuario(motivo).dataCriacao(agora).dataAtualizacao(agora).build());
        return desistiu;
    }

    static boolean recuperavel(AcaoPendente acao) {
        String observacao = acao.getObservacaoUsuario();
        return semSessao(acao) || LIMITE_LOCAL.equals(observacao) || SEM_REDE.equals(observacao);
    }

    static boolean semSessao(AcaoPendente acao) {
        String observacao = acao.getObservacaoUsuario();
        return observacao != null && observacao.contains(MARCA_SEM_SESSAO);
    }

    /** Projeto que nao volta sozinho: ja tratado, ou adiado antes e hoje recusado, enviado ou frio. */
    static boolean encerrada(AcaoPendenteRepository repositorio, Projeto projeto, boolean jaProcessado) {
        boolean jaAdiada = repositorio.existsByPlataformaAndProjetoIdAndTipoInAndObservacaoUsuarioInAndDataCriacaoBefore(
            PlataformaProjetoHelper.plataformaOuPadrao(projeto), projeto.getId(), TIPOS,
            List.of(LIMITE_LOCAL, SEM_SESSAO, SEM_REDE), LocalDateTime.now());
        return (jaProcessado || jaAdiada) && !pendente(repositorio, projeto);
    }

    static boolean pendente(AcaoPendenteRepository repositorio, Projeto projeto) {
        PlataformaFreela plataforma = PlataformaProjetoHelper.plataformaOuPadrao(projeto);
        // So a ultima tentativa conta: recusa do operador ou envio sem confirmacao depois dela encerra o assunto.
        return repositorio.findFirstByPlataformaAndProjetoIdAndTipoInOrderByIdDesc(plataforma, projeto.getId(), TIPOS)
                .filter(ultima -> ultima.getStatus() == StatusAcaoPendente.ERRO && recuperavel(ultima))
                .filter(ultima -> !esfriou(repositorio, plataforma, projeto))
                .isPresent()
            && TIPOS.stream().allMatch(tipo -> repositorio.countByPlataformaAndProjetoIdAndTipoAndStatusIn(
                plataforma, projeto.getId(), tipo,
                List.of(StatusAcaoPendente.APROVADA, StatusAcaoPendente.EXECUTADA)) == 0);
    }

    /**
     * O projeto adiado por limite, sessao ou rede pode ja ter saido da listagem da plataforma: sem isto, o
     * que apareceu com a sessao expirada durante a noite se perderia. Um por ciclo, o mais antigo.
     */
    static List<Projeto> proxima(ProjetoRepository repositorio, PlataformaFreela plataforma) {
        return repositorio.findComPrimeiroContatoAdiado(
            plataforma, TIPOS, List.of(LIMITE_LOCAL, SEM_SESSAO, SEM_REDE),
            LocalDateTime.now().minus(VALIDADE), PageRequest.of(0, 1));
    }

    /** O prazo corre desde o primeiro adiamento: uma falha nova nao o renova. */
    private static boolean esfriou(AcaoPendenteRepository repositorio, PlataformaFreela plataforma, Projeto projeto) {
        return repositorio.existsByPlataformaAndProjetoIdAndTipoInAndObservacaoUsuarioInAndDataCriacaoBefore(
            plataforma, projeto.getId(), TIPOS, List.of(LIMITE_LOCAL, SEM_SESSAO, SEM_REDE), LocalDateTime.now().minus(VALIDADE));
    }
}
