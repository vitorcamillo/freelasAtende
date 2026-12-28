package com.freelasatende.service.impl;

import com.freelasatende.model.dto.ConexoesDisponiveis;
import com.freelasatende.model.dto.PaginaLance;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.service.interfaceServico.TelegramService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.function.Consumer;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.model.enums.TipoServico.APLICATIVO;
import static com.freelasatende.model.enums.TipoServico.SITE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class Lance99ServiceTest {
    private final MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
    private final MarketplaceAdapterRegistry registry = mock(MarketplaceAdapterRegistry.class);
    private final TabelaPrecoLanceService tabela = mock(TabelaPrecoLanceService.class);
    private final AcaoPendenteRepository acoes = mock(AcaoPendenteRepository.class);
    private final com.freelasatende.repository.InteracaoRepository interacoes =
        mock(com.freelasatende.repository.InteracaoRepository.class);
    private final TelegramService telegram = mock(TelegramService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<TelegramService> provider = mock(ObjectProvider.class);
    private final Lance99Service service = new Lance99Service(tabela, acoes, registry, interacoes, provider);
    private final Projeto projeto = Projeto.builder().id(1L).plataforma(FREELAS_99).titulo("Site profissional").build();

    @BeforeEach
    void preparar() {
        when(registry.para(FREELAS_99)).thenReturn(adapter);
        doAnswer(invocation -> {
            Consumer<TelegramService> consumer = invocation.getArgument(0);
            consumer.accept(telegram);
            return null;
        }).when(provider).ifAvailable(any());
        when(adapter.obterConexoesDisponiveis()).thenReturn(ConexoesDisponiveis.builder().total(51).build());
    }

    @Test
    void mediaComDescontoMesmoSeRegistroFalhar() {
        var media = new BigDecimal("1000");
        when(adapter.lerPaginaLance(projeto)).thenReturn(new PaginaLance(media, 7, false, null, true));
        doThrow(new IllegalStateException()).when(tabela).registrarMedia(1L, SITE, media);
        var proposta = service.sugerir(projeto);
        verify(tabela).registrarMedia(1L, SITE, media);
        assertEquals(new BigDecimal("900.00"), proposta.getValorProposto());
        assertEquals(media, proposta.getMediaMercado());
        assertEquals(7, proposta.getPrazoDias());
        assertNull(proposta.getValorMinimo());
        assertEquals("media do site R$ 1.000,00 menos 10%", proposta.getOrigemValor());
    }

    @Test
    void tabelaSemMediaEPisoParaMediaBaixa() {
        when(tabela.precoAtual(SITE)).thenReturn(new BigDecimal("770"));
        when(adapter.lerPaginaLance(projeto)).thenReturn(new PaginaLance(null, null, false, null, true),
            new PaginaLance(BigDecimal.TEN, null, false, null, true));
        assertEquals(new BigDecimal("770.00"), service.sugerir(projeto).getValorProposto());
        var piso = service.sugerir(projeto);
        assertEquals(0, SITE.piso().compareTo(piso.getValorProposto()));
        assertTrue(piso.getOrigemValor().endsWith("(elevado ao piso)"));
    }

    @Test
    void desconhecidoUsaSite() {
        projeto.setTitulo("Botao");
        when(adapter.lerPaginaLance(projeto)).thenReturn(new PaginaLance(null, null, false, null, true));
        var proposta = service.sugerir(projeto);
        verify(tabela).precoAtual(SITE);
        assertNull(proposta.getTipoServico());
    }

    @Test
    void revalidaEstoqueContandoReservasDeOutrasInstancias() {
        when(acoes.countByPlataformaAndTipoAndStatus(FREELAS_99, TipoAcaoPendente.ENVIAR_PROPOSTA,
            StatusAcaoPendente.APROVADA)).thenReturn(2L, 1L);
        assertFalse(service.temReservaParaEnvio());
        assertTrue(service.temReservaParaEnvio());
        when(adapter.obterConexoesDisponiveis()).thenReturn(ConexoesDisponiveis.builder().total(50).build());
        assertFalse(service.temReservaParaEnvio());
    }

    @Test
    void aplicativoComApiUsaMaiorPisoSemClassificar() {
        projeto.setTitulo("Aplicativo com API");
        when(tabela.precoAtual(APLICATIVO)).thenReturn(new BigDecimal("3600"));
        when(adapter.lerPaginaLance(projeto)).thenReturn(new PaginaLance(null, null, false, null, true),
            new PaginaLance(new BigDecimal("100"), null, false, null, true));

        var proposta = service.sugerir(projeto);
        verify(tabela).precoAtual(APLICATIVO);
        assertNull(proposta.getTipoServico());
        assertEquals(new BigDecimal("3600.00"), proposta.getValorProposto());
        assertTrue(proposta.getValorProposto().compareTo(APLICATIVO.piso()) >= 0);
        assertEquals(new BigDecimal("3000.00"), service.sugerir(projeto).getValorProposto());
    }

    @Test
    void reservaPausaPorDezMinutosEAvisaUmaVezMesmoAposReconsulta() {
        ReflectionTestUtils.setField(service, "enabled", true);
        assertFalse(service.pausado(FREELAS_99));
        when(adapter.obterConexoesDisponiveis()).thenReturn(ConexoesDisponiveis.builder().total(50).build());
        var inicio = LocalDateTime.now();
        assertTrue(service.pausado(FREELAS_99));
        var ate = (LocalDateTime) ReflectionTestUtils.getField(service, "pausadoAte");
        assertFalse(ate.isBefore(inicio.plusMinutes(10)));
        assertFalse(ate.isAfter(LocalDateTime.now().plusMinutes(10)));
        assertTrue(service.pausado(FREELAS_99));
        verify(adapter, times(2)).obterConexoesDisponiveis();
        ReflectionTestUtils.setField(service, "pausadoAte", null);
        assertTrue(service.pausado(FREELAS_99));
        verify(adapter, times(3)).obterConexoesDisponiveis();
        verify(telegram).enviarNotificacao(anyString());
    }

    @Test
    void estoqueNaoLidoPausaSemAviso() {
        ReflectionTestUtils.setField(service, "enabled", true);
        when(adapter.obterConexoesDisponiveis()).thenReturn(new ConexoesDisponiveis()).thenReturn(null)
            .thenThrow(new IllegalStateException());
        for (int i = 0; i < 3; i++) {
            ReflectionTestUtils.setField(service, "pausadoAte", null);
            assertTrue(service.pausado(FREELAS_99));
        }
        verify(adapter, times(3)).obterConexoesDisponiveis();
        verifyNoInteractions(telegram);
    }

    @Test
    void falhaDoTelegramMantemPausa() {
        ReflectionTestUtils.setField(service, "enabled", true);
        when(adapter.obterConexoesDisponiveis()).thenReturn(ConexoesDisponiveis.builder().total(49).build());
        doThrow(new IllegalStateException()).when(telegram).enviarNotificacao(anyString());
        assertTrue(service.pausado(FREELAS_99));
        verify(telegram).enviarNotificacao(anyString());
    }

    @Test
    void reservaInsuficienteNoEnvioDeixaPausado() {
        ReflectionTestUtils.setField(service, "enabled", true);
        when(acoes.countByPlataformaAndTipoAndStatus(FREELAS_99, TipoAcaoPendente.ENVIAR_PROPOSTA,
            StatusAcaoPendente.APROVADA)).thenReturn(2L);
        assertFalse(service.temReservaParaEnvio());
        assertTrue(service.pausado(FREELAS_99));
        verify(adapter).obterConexoesDisponiveis();
    }

    @Test
    void padraoSuspeitoEmAcaoPausaEAvisa() {
        ReflectionTestUtils.setField(service, "enabled", true);
        when(acoes.existsByPlataformaAndTipoAndStatusAndDataAtualizacaoAfterAndObservacaoUsuarioContainingIgnoreCase(
            eq(FREELAS_99), eq(TipoAcaoPendente.ENVIAR_PROPOSTA), eq(StatusAcaoPendente.ERRO), any(),
            eq("padrao suspeito"))).thenReturn(true);
        assertTrue(service.pausado(FREELAS_99));
        verify(telegram).enviarNotificacao(contains("padrao suspeito"));
    }

    @Test
    void padraoSuspeitoEmInteracaoPausaEAvisa() {
        ReflectionTestUtils.setField(service, "enabled", true);
        when(interacoes.existsByPlataformaAndTipoAndDataAfterAndConteudoContaining(eq(FREELAS_99),
            eq(com.freelasatende.model.enums.TipoInteracao.ERRO_SISTEMA), any(), eq("padrao suspeito"))).thenReturn(true);
        assertTrue(service.pausado(FREELAS_99));
        verify(telegram).enviarNotificacao(contains("padrao suspeito"));
    }

    @Test
    void lanceExistenteInterrompeSugestao() {
        when(adapter.lerPaginaLance(projeto)).thenReturn(new PaginaLance(null, null, true, null, true));
        var erro = assertThrows(MarketplaceAdapterException.class, () -> service.sugerir(projeto));
        assertEquals("Ja existe lance neste projeto", erro.getMessage());
        assertEquals(MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL, erro.getType());
        verifyNoInteractions(tabela);
    }

    @Test
    void somente99ComChaveLigada() {
        assertFalse(service.ativo(FREELAS_99));
        assertFalse(service.pausado(FREELAS_99));
        ReflectionTestUtils.setField(service, "enabled", true);
        assertTrue(service.ativo(FREELAS_99));
        assertFalse(service.ativo(PlataformaFreela.WORKANA));
        assertFalse(service.pausado(PlataformaFreela.WORKANA));
        verifyNoInteractions(registry, adapter);
    }
}
