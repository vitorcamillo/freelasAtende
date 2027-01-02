package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelasConfig;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

import static com.freelasatende.service.impl.MarketplaceAdapterErrorType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScraperServiceImplLanceTest {
    private static final String NOVO = "<div class='bid'><button id='btnConcluirEnvioProposta'></button></div>";
    private static final String EXISTENTE = "<div class='bid'><h2 class='title'>Melhorar proposta</h2>"
        + "<button id='btnConcluirEnvioProposta'></button></div>";
    private static String oferta(String valor) {
        return EXISTENTE.replace("<button", "<input id='oferta' value='" + valor + "'><button");
    }

    private final ObjectMapper mapper = new ObjectMapper();
    private final ScraperHttpClient http = mock(ScraperHttpClient.class);
    private final ScraperServiceImpl scraper = new ScraperServiceImpl(null, new FreelasConfig(), mapper);
    private final Projeto projeto = Projeto.builder().id(42L).build();
    private final Proposta proposta = Proposta.builder().valorProposto(new BigDecimal("366.665")).prazoDias(7).build();

    ScraperServiceImplLanceTest() {
        ReflectionTestUtils.setField(scraper, "httpClient", http);
    }

    private void pagina(String html) throws Exception {
        when(http.get(endsWith("/project/bid/projeto-42"), any())).thenReturn(html);
    }

    private void resposta(String corpo) throws Exception {
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(302);
        when(resposta.body()).thenReturn(corpo);
        when(http.postJson(any(), any(), any())).thenReturn(resposta);
    }

    private JsonNode corpoUnico(String rota) throws Exception {
        var corpo = ArgumentCaptor.forClass(String.class);
        verify(http).postJson(any(), corpo.capture(), any());
        verify(http).postJson(endsWith("/services/project/" + rota), any(), any());
        assertFalse(corpo.getValue().contains("confirmarPadraoDetectado"));
        JsonNode json = mapper.readTree(corpo.getValue());
        assertFalse(json.path("confirmarAcao").asBoolean(true));
        return json;
    }

    @Test
    void saldoVemDoPainelMesmoSemMovimentoNoMes() throws Exception {
        when(http.get(endsWith("/dashboard"), any())).thenReturn("<p><b>Conexões disponíveis:</b> 757</p>");
        assertEquals(757, scraper.obterConexoesDisponiveis().getTotal());
        verify(http, never()).get(endsWith("/connections/stock"), any());
    }

    @Test
    void semSaldoNoPainelUsaOEstoqueDoMes() throws Exception {
        when(http.get(endsWith("/dashboard"), any())).thenReturn("<h1>Dashboard</h1>");
        when(http.get(endsWith("/connections/stock"), any())).thenReturn(
            "<p>Total no Estoque 31/12/2026 1 conexão usada 758</p>", "<p>Nenhum registro no período informado.</p>");
        assertEquals(758, scraper.obterConexoesDisponiveis().getTotal());
        assertNull(scraper.obterConexoesDisponiveis().getTotal());
    }

    @Test
    void enviaPrazoEValorArredondado() throws Exception {
        when(http.get(any(), any())).thenReturn(NOVO, EXISTENTE);
        resposta("");
        assertSame(proposta, scraper.enviarProposta(projeto, proposta));
        var json = corpoUnico("enviarProposta");
        assertEquals("366.67", json.get("oferta").asText());
        assertEquals(7, json.get("duracaoEstimada").asInt());
        assertTrue(json.get("novaProposta").asBoolean());
    }

    @Test
    void respostaOkSemLanceNaPaginaFicaIncerta() throws Exception {
        pagina(NOVO);
        resposta("false");
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.enviarProposta(projeto, proposta)).getType());
        corpoUnico("enviarProposta");
    }

    @Test
    void falhaAoConferirFicaIncerta() throws Exception {
        when(http.get(any(), any())).thenReturn(NOVO).thenThrow(new HttpTimeoutException("GET"));
        resposta("");
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.enviarProposta(projeto, proposta)).getType());
    }

    @Test
    void melhoraComPrazoPadrao() throws Exception {
        proposta.setOfertaOriginal(new BigDecimal("400"));
        when(http.get(any(), any())).thenReturn(oferta("400,00"), oferta("366,67"));
        resposta("");
        proposta.setPrazoDias(null);
        assertSame(proposta, scraper.melhorarProposta(projeto, proposta));
        var json = corpoUnico("melhorarProposta");
        assertFalse(json.get("novaProposta").asBoolean());
        assertEquals(1, json.get("duracaoEstimada").asInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {EXISTENTE, "<div class='bid'></div>"})
    void impedeEnvioSemFormularioOuComLance(String html) throws Exception {
        pagina(html);
        assertEquals(OPERACAO_INDISPONIVEL, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.enviarProposta(projeto, proposta)).getType());
        verify(http, never()).postJson(any(), any(), any());
    }

    @Test
    void naoSobrescreveAlteracaoManual() throws Exception {
        proposta.setOfertaOriginal(new BigDecimal("400"));
        pagina(oferta("450,00"));
        assertEquals(OPERACAO_INDISPONIVEL, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.melhorarProposta(projeto, proposta)).getType());
        verify(http, never()).postJson(any(), any(), any());
    }

    @Test
    void melhoriaSemAlteracaoFicaIncerta() throws Exception {
        proposta.setOfertaOriginal(new BigDecimal("400"));
        pagina(oferta("400,00"));
        resposta("");
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.melhorarProposta(projeto, proposta)).getType());
        corpoUnico("melhorarProposta");
    }

    @Test
    void impedeMelhoriaSemLance() throws Exception {
        pagina(NOVO);
        assertEquals(OPERACAO_INDISPONIVEL, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.melhorarProposta(projeto, proposta)).getType());
        verify(http, never()).postJson(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PadraoSuspeito", "PADRAO+SUSPEITO", "100% Padr%C3%A3o%20suspeito"})
    void naoConfirmaNemRepete(String texto) throws Exception {
        pagina(NOVO);
        resposta(texto);
        var erro = assertThrows(MarketplaceAdapterException.class, () -> scraper.enviarProposta(projeto, proposta));
        assertEquals(OPERACAO_INDISPONIVEL, erro.getType());
        assertEquals("99Freelas pediu confirmacao de padrao suspeito", erro.getMessage());
        corpoUnico("enviarProposta");
    }

    @Test
    void distingueTimeoutAntesEDepoisDoPost() throws Exception {
        when(http.get(any(), any())).thenThrow(new HttpTimeoutException("GET")).thenReturn(NOVO);
        when(http.postJson(any(), any(), any())).thenThrow(new HttpTimeoutException("POST"));
        assertEquals(FALHA_REDE, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.enviarProposta(projeto, proposta)).getType());
        verify(http, never()).postJson(any(), any(), any());
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> scraper.enviarProposta(projeto, proposta)).getType());
        corpoUnico("enviarProposta");
    }
}
