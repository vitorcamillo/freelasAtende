package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.Proposta;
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
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A proposta automatica so executa a acao que ela mesma criou: a que espera o operador e dele. */
class AutoAtendimentoPropostaEmRevisaoTest {

    private final AcaoPendenteRepository acoes = mock(AcaoPendenteRepository.class);
    private final ProjetoRepository projetos = mock(ProjetoRepository.class);
    private final AutoAtendimentoProjetoHandler.Hooks hooks = mock(AutoAtendimentoProjetoHandler.Hooks.class);
    private final Proposta proposta = Proposta.builder().valorProposto(new BigDecimal("250"))
        .mensagem("Proposta tecnica completa com escopo, prazo e entregaveis bem definidos.").build();
    private Projeto projeto;
    private AutoAtendimentoProjetoHandler handler;

    @BeforeEach
    void preparar() {
        MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(PlataformaFreela.UPWORK);
        when(acoes.transicaoAtomicaDeStatus(any(), any(), any(), any())).thenReturn(1);
        projeto = Projeto.builder().id(PlataformaFreela.UPWORK.idInterno(77L)).idExterno(77L)
            .plataforma(PlataformaFreela.UPWORK).titulo("API Java").urlProjeto("https://example.local/job/77").build();
        handler = new AutoAtendimentoProjetoHandler(new ObjectMapper(), acoes, projetos, new OperationalSafetyPolicy(),
            new MarketplaceAdapterRegistry(List.of(adapter), PlataformaFreela.UPWORK.key()),
            mock(GerenciadorConexoesService.class), null, hooks, true, false);
    }

    @Test
    @DisplayName("Proposta que ja aguardava aprovacao nao e executada sozinha quando o modo muda")
    void propostaQueJaAguardavaNaoEExecutada() throws Exception {
        AcaoPendente emRevisao = acao(TipoAcaoPendente.ENVIAR_PROPOSTA);
        when(acoes.findFirstByPlataformaAndProjetoIdAndStatusOrderByDataCriacaoDesc(
            PlataformaFreela.UPWORK, projeto.getId(), StatusAcaoPendente.PENDENTE)).thenReturn(Optional.of(emRevisao));
        devolver(emRevisao);

        handler.tratarProposta(projeto, proposta, ModoSistema.LIVRE);

        verify(hooks, never()).executarAcao(any());
        assertEquals(StatusAcaoPendente.PENDENTE, emRevisao.getStatus());
    }

    @Test
    @DisplayName("Acao de outro tipo devolvida para o projeto nao e executada como proposta")
    void acaoDeOutroTipoNaoEExecutada() throws Exception {
        devolver(acao(TipoAcaoPendente.RESPONDER_CONVERSA));

        handler.tratarProposta(projeto, proposta, ModoSistema.LIVRE);

        verify(hooks, never()).executarAcao(any());
    }

    @Test
    @DisplayName("Quem perde a disputa pela acao nao envia")
    void semPosseDaAcaoNaoEnvia() throws Exception {
        devolver(acao(TipoAcaoPendente.ENVIAR_PROPOSTA));
        when(acoes.transicaoAtomicaDeStatus(any(), any(), any(), any())).thenReturn(0);

        handler.tratarProposta(projeto, proposta, ModoSistema.LIVRE);

        verify(hooks, never()).executarAcao(any());
    }

    @Test
    @DisplayName("Sessao expirada no envio da proposta deixa o projeto para depois do login")
    void sessaoExpiradaAdiaAProposta() throws Exception {
        AcaoPendente acao = acao(TipoAcaoPendente.ENVIAR_PROPOSTA);
        devolver(acao);
        doThrow(new MarketplaceAdapterException(PlataformaFreela.UPWORK,
            MarketplaceAdapterErrorType.FALHA_AUTENTICACAO, "Upwork pediu login")).when(hooks).executarAcao(acao);

        handler.tratarProposta(projeto, proposta, ModoSistema.LIVRE);

        assertEquals(StatusAcaoPendente.ERRO, acao.getStatus());
        assertNotEquals(Boolean.TRUE, projeto.getFoiProcessado());
        assertEquals(StatusProjeto.EM_ANALISE, projeto.getStatus());
        verify(hooks).registrarInteracao(eq(projeto), eq(TipoInteracao.MENSAGEM_ERRO), contains("Upwork pediu login"),
            eq(ModoSistema.LIVRE));
    }

    private void devolver(AcaoPendente acao) {
        when(hooks.criarOuRecuperarAcaoProjeto(eq(projeto), eq(TipoAcaoPendente.ENVIAR_PROPOSTA), any(), any(), any(),
            any())).thenReturn(acao);
    }

    private AcaoPendente acao(TipoAcaoPendente tipo) {
        return AcaoPendente.builder().id(900L).plataforma(PlataformaFreela.UPWORK).projetoId(projeto.getId())
            .tipo(tipo).status(StatusAcaoPendente.PENDENTE).build();
    }
}
