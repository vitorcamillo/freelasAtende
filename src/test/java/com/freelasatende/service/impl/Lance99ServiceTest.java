package com.freelasatende.service.impl;

import com.freelasatende.model.dto.ConexoesDisponiveis;
import com.freelasatende.model.dto.PaginaLance;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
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
    private final Lance99Service service = new Lance99Service(tabela, acoes, registry, interacoes);
    private final Projeto projeto = Projeto.builder().id(1L).plataforma(FREELAS_99).titulo("Site profissional").build();

    @BeforeEach
    void preparar() {
        when(registry.para(FREELAS_99)).thenReturn(adapter);
        when(acoes.contarLancesExecutados(FREELAS_99)).thenReturn(20L);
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
        assertFalse(proposta.isExigeAprovacao());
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
    void desconhecidoUsaSiteComAprovacao() {
        projeto.setTitulo("Botao");
        when(adapter.lerPaginaLance(projeto)).thenReturn(new PaginaLance(null, null, false, null, true));
        var proposta = service.sugerir(projeto);
        verify(tabela).precoAtual(SITE);
        assertNull(proposta.getTipoServico());
        assertTrue(proposta.isExigeAprovacao());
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
    void limitesEFalhaDeConsulta() {
        when(acoes.contarLancesExecutados(FREELAS_99)).thenReturn(19L, 20L);
        assertTrue(service.exigeAprovacao(SITE));
        assertFalse(service.exigeAprovacao(SITE));
        when(adapter.obterConexoesDisponiveis()).thenReturn(ConexoesDisponiveis.builder().total(50).build(),
            new ConexoesDisponiveis()).thenThrow(new IllegalStateException());
        assertTrue(service.exigeAprovacao(SITE));
        assertTrue(service.exigeAprovacao(SITE));
        assertTrue(service.exigeAprovacao(SITE));
    }

    @Test
    void padraoSuspeitoBloqueiaPorUmDia() {
        when(acoes.existsByPlataformaAndTipoAndStatusAndDataAtualizacaoAfterAndObservacaoUsuarioContainingIgnoreCase(
            eq(FREELAS_99), eq(TipoAcaoPendente.ENVIAR_PROPOSTA), eq(StatusAcaoPendente.ERRO), any(),
            eq("padrao suspeito"))).thenReturn(true, false);
        assertTrue(service.exigeAprovacao(SITE));
        assertFalse(service.exigeAprovacao(SITE));
        when(interacoes.existsByPlataformaAndTipoAndDataAfterAndConteudoContaining(eq(FREELAS_99),
            eq(com.freelasatende.model.enums.TipoInteracao.ERRO_SISTEMA), any(), eq("padrao suspeito"))).thenReturn(true);
        assertTrue(service.exigeAprovacao(SITE));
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
        ReflectionTestUtils.setField(service, "enabled", true);
        assertTrue(service.ativo(FREELAS_99));
        assertFalse(service.ativo(PlataformaFreela.WORKANA));
    }
}
