package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.dto.PaginaLance;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Proposta;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.service.interfaceServico.HistoricoService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.service.interfaceServico.TelegramService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.model.enums.TipoServico.AUTOMACAO;
import static com.freelasatende.model.enums.TipoServico.SITE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RevisaoLance99ServiceTest {
    private final LocalDateTime agora = LocalDateTime.of(2026, 12, 28, 9, 0);
    private final Lance99Service lance = mock(Lance99Service.class);
    private final AcaoPendenteRepository acoes = mock(AcaoPendenteRepository.class);
    private final InteracaoRepository interacoes = mock(InteracaoRepository.class);
    private final MarketplaceAdapterRegistry registry = mock(MarketplaceAdapterRegistry.class);
    private final MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
    private final TabelaPrecoLanceService tabela = mock(TabelaPrecoLanceService.class);
    private final HistoricoService historico = mock(HistoricoService.class);
    private final TelegramService telegram = mock(TelegramService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final RevisaoLance99Service service = new RevisaoLance99Service(lance, acoes, interacoes,
        registry, tabela, historico, telegram, mapper);

    @BeforeEach
    void preparar() throws Exception {
        ReflectionTestUtils.setField(service, "escritaReal", true);
        when(lance.ativo(FREELAS_99)).thenReturn(true);
        when(registry.para(FREELAS_99)).thenReturn(adapter);
        when(acoes.reivindicarRevisaoDoLance(anyLong(), eq(agora))).thenReturn(1);
        when(adapter.melhorarProposta(any(), any())).thenAnswer(i -> i.getArgument(1));
        lote(acao(1L, null));
        pagina("911.11", "900.00");
    }

    private AcaoPendente acao(long id, BigDecimal media) throws Exception {
        var payload = PropostaPayload.builder().projetoId(id).projetoIdExterno(id).tituloProjeto("Loja")
            .urlProjeto("/loja").valorProposto(new BigDecimal("900")).tipoServico(SITE)
            .mensagem("Texto original").prazoDias(7).mediaMercado(media).build();
        return AcaoPendente.builder().id(id).projetoId(id).payloadJson(mapper.writeValueAsString(payload)).build();
    }

    private void lote(AcaoPendente... itens) {
        when(acoes.buscarLancesParaRevisar(FREELAS_99, agora.minusHours(72), agora.minusHours(1),
            PageRequest.of(0, 100))).thenReturn(List.of(itens));
    }

    private void pagina(String media, String oferta) {
        when(adapter.lerPaginaLance(any())).thenReturn(new PaginaLance(media == null ? null : new BigDecimal(media),
            15, oferta != null, oferta == null ? null : new BigDecimal(oferta), true));
    }

    private void verificarEncerramento() {
        service.revisar(agora);
        verify(acoes).reivindicarRevisaoDoLance(1L, agora);
        verify(adapter, never()).melhorarProposta(any(), any());
    }

    @Test
    void avancaParaSegundaPaginaQuandoPrimeiraJaConferida() throws Exception {
        pagina(null, "900");
        var primeira = new AcaoPendente[100];
        for (int i = 0; i < primeira.length; i++) primeira[i] = acao(i + 1L, null);
        lote(primeira);
        var ultima = acao(101L, null);
        when(acoes.buscarLancesParaRevisar(FREELAS_99, agora.minusHours(72), agora.minusHours(1),
            PageRequest.of(1, 100))).thenReturn(List.of(ultima));
        for (int i = 0; i < 6; i++) service.revisar(agora);
        verify(adapter).lerPaginaLance(argThat(p -> p.getId().equals(101L)));
    }

    @Test
    void semMediaPodeTentarNovamente() {
        pagina(null, "900");
        service.revisar(agora);
        verify(acoes, never()).reivindicarRevisaoDoLance(anyLong(), any());
        verify(adapter, never()).melhorarProposta(any(), any());
    }

    @Test
    void semMediaSoReleAPaginaDepoisDeDuasHoras() throws Exception {
        pagina(null, "900");
        var item = acao(1L, null);
        when(acoes.buscarLancesParaRevisar(any(), any(), any(), any())).thenReturn(List.of(item));
        service.revisar(agora);
        service.revisar(agora.plusHours(1));
        verify(adapter, times(1)).lerPaginaLance(any());
        service.revisar(agora.plusHours(2));
        verify(adapter, times(2)).lerPaginaLance(any());
    }

    @Test
    void descontaDezPorCentoPreservandoTextoEPrazo() {
        service.revisar(agora);
        var proposta = ArgumentCaptor.forClass(Proposta.class);
        var ordem = inOrder(acoes, adapter);
        ordem.verify(acoes).reivindicarRevisaoDoLance(1L, agora);
        ordem.verify(adapter).melhorarProposta(argThat(p -> FREELAS_99 == p.getPlataforma()
            && p.getId().equals(1L) && p.getIdExterno().equals(1L) && "/loja".equals(p.getUrlProjeto())),
            proposta.capture());
        var enviada = proposta.getValue();
        assertEquals(new BigDecimal("900"), enviada.getOfertaOriginal());
        assertEquals(new BigDecimal("820.00"), enviada.getValorProposto());
        assertEquals(new BigDecimal("911.11"), enviada.getMediaMercado());
        assertEquals(SITE, enviada.getTipoServico());
        assertEquals("Texto original", enviada.getMensagem());
        assertEquals(7, enviada.getPrazoDias());
        verify(historico).registrarInteracao(any());
        verify(telegram).enviarNotificacao("Lance ajustado no 99Freelas: Loja | R$ 900,00 → R$ 820,00 (média do site: R$ 911,11)");
    }

    @Test
    void alteracaoManualEntreLeiturasEncerraRevisaoSemErro() {
        when(adapter.melhorarProposta(any(), any())).thenAnswer(i -> {
            var pagina = new PaginaLance(new BigDecimal("911.11"), 15, true, new BigDecimal("950"), true);
            Freelas99LancePayload.validarOferta(pagina, i.getArgument(1), false);
            return null;
        });
        service.revisar(agora);
        verify(acoes).reivindicarRevisaoDoLance(1L, agora);
        verify(acoes, never()).liberarRevisaoDoLance(anyLong());
        verifyNoInteractions(historico);
        verify(telegram).enviarNotificacao(contains("Revisão encerrada sem envio"));
        verifyNoMoreInteractions(telegram);
    }

    @Test
    void respeitaPiso() {
        pagina("100", "900");
        service.revisar(agora);
        verify(adapter).melhorarProposta(any(), argThat(p -> p.getValorProposto().compareTo(SITE.piso()) == 0));
    }

    @Test
    void outraInstanciaGanhou() {
        when(acoes.reivindicarRevisaoDoLance(1L, agora)).thenReturn(0);
        verificarEncerramento();
        verifyNoInteractions(historico, telegram);
    }

    @Test
    void ofertaManual() {
        pagina("911.11", "888");
        verificarEncerramento();
    }

    @Test
    void semProposta() {
        pagina("911.11", null);
        verificarEncerramento();
    }

    @Test
    void clienteRespondeu() {
        when(interacoes.existsByPlataformaAndProjetoIdAndTipo(FREELAS_99, 1L,
            com.freelasatende.model.enums.TipoInteracao.MENSAGEM_RECEBIDA)).thenReturn(true);
        verificarEncerramento();
    }

    @Test
    void clienteRespondeuMasSoExisteOCard() {
        when(acoes.countByPlataformaAndProjetoIdAndTipoAndStatusIn(eq(FREELAS_99), eq(1L),
            eq(com.freelasatende.model.enums.TipoAcaoPendente.RESPONDER_CONVERSA), any())).thenReturn(1L);
        verificarEncerramento();
    }

    @Test
    void diferencaPequena() {
        pagina("990", "900");
        verificarEncerramento();
    }

    @Test
    void doisPorCentoExatosPermitemAjuste() {
        pagina("980", "900");
        service.revisar(agora);
        verify(adapter).melhorarProposta(any(), any());
    }

    @Test
    void tipoIndefinidoAjustaPeloMercadoSemEnsinarATabela() throws Exception {
        var payload = PropostaPayload.builder().projetoId(1L).projetoIdExterno(1L).tituloProjeto("Site com painel")
            .urlProjeto("/site").valorProposto(new BigDecimal("3500")).mensagem("Texto").prazoDias(7).build();
        lote(AcaoPendente.builder().id(1L).projetoId(1L).payloadJson(mapper.writeValueAsString(payload)).build());
        pagina("308.92", "3500");
        service.revisar(agora);
        verify(adapter).melhorarProposta(any(), argThat(p -> p.getValorProposto().compareTo(SITE.piso()) == 0));
        verify(tabela, never()).registrarMedia(any(), any(), any());
    }

    @Test
    void nasceuDaMedia() throws Exception {
        lote(acao(1L, BigDecimal.TEN));
        verificarEncerramento();
        verify(tabela).registrarMedia(1L, SITE, new BigDecimal("911.11"));
    }

    @Test
    void falhaNaoImpedeProximo() throws Exception {
        lote(acao(1L, null), acao(2L, null));
        doThrow(new IllegalStateException()).doAnswer(i -> i.getArgument(1))
            .when(adapter).melhorarProposta(any(), any());
        service.revisar(agora);
        verify(telegram).enviarNotificacao(contains("não confirmado"));
        verify(telegram).enviarNotificacao(startsWith("Lance ajustado"));
        verify(acoes).reivindicarRevisaoDoLance(1L, agora);
        verify(acoes).reivindicarRevisaoDoLance(2L, agora);
    }

    @Test
    void falhaAntesDoEnvioDevolveARevisao() {
        doThrow(new MarketplaceAdapterException(FREELAS_99, MarketplaceAdapterErrorType.FALHA_REDE, "timeout"))
            .when(adapter).melhorarProposta(any(), any());
        service.revisar(agora);
        verify(acoes).liberarRevisaoDoLance(1L);
        verifyNoInteractions(telegram);
    }

    @Test
    void envioIncertoNaoERepetido() {
        doThrow(new MarketplaceAdapterException(FREELAS_99, MarketplaceAdapterErrorType.ENVIO_INCERTO, "timeout"))
            .when(adapter).melhorarProposta(any(), any());
        service.revisar(agora);
        verify(acoes, never()).liberarRevisaoDoLance(anyLong());
        verify(historico).registrarInteracao(any());
    }

    @Test
    void confirmacaoInterrompeCiclo() throws Exception {
        lote(acao(1L, null), acao(2L, null));
        doThrow(new MarketplaceAdapterException(FREELAS_99,
            MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL, "padrao suspeito"))
            .when(adapter).melhorarProposta(any(), any());
        service.revisar(agora);
        verify(telegram).enviarNotificacao(contains("pediu confirmação"));
        verify(adapter).lerPaginaLance(any());
        verify(historico).registrarInteracao(argThat(i -> i.getConteudo().contains("padrao suspeito")));
        verify(acoes, never()).reivindicarRevisaoDoLance(2L, agora);
    }

    @Test
    void escritaDesligada() {
        ReflectionTestUtils.setField(service, "escritaReal", false);
        service.revisar(agora);
        verifyNoInteractions(acoes, adapter);
    }

    @Test
    void inativo() {
        when(lance.ativo(FREELAS_99)).thenReturn(false);
        service.revisar(agora);
        service.atualizarTabela(agora);
        verifyNoInteractions(acoes, tabela);
    }

    @Test
    void consolidaMudancas() {
        when(tabela.atualizarSemanal(agora)).thenReturn(List.of(
            new TabelaPrecoLanceService.MudancaPreco(SITE, SITE.precoInicial(), BigDecimal.valueOf(820), 12),
            new TabelaPrecoLanceService.MudancaPreco(AUTOMACAO, AUTOMACAO.precoInicial(), BigDecimal.valueOf(950), 10)));
        service.atualizarTabela(agora);
        verify(telegram).enviarNotificacao("Site: R$ 900,00 → R$ 820,00 (12 projetos)\n"
            + "Automação: R$ 1.200,00 → R$ 950,00 (10 projetos)");
        verifyNoMoreInteractions(telegram);
    }

    @Test
    void tabelaInalterada() {
        service.atualizarTabela(agora);
        verify(tabela).atualizarSemanal(agora);
        verifyNoInteractions(telegram);
    }

    @Test
    void falhaDoTelegramNaoPropaga() {
        when(tabela.atualizarSemanal(agora)).thenReturn(List.of(
            new TabelaPrecoLanceService.MudancaPreco(SITE, SITE.precoInicial(), BigDecimal.valueOf(820), 12)));
        doThrow(new IllegalStateException()).when(telegram).enviarNotificacao(anyString());
        assertDoesNotThrow(() -> service.atualizarTabela(agora));
        verify(tabela).atualizarSemanal(agora);
    }
}
