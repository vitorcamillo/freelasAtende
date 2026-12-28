package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelasConfig;
import com.freelasatende.service.interfaceServico.AutenticacaoService;
import java.net.http.HttpClient;
import java.util.concurrent.TimeoutException;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

import static com.freelasatende.service.impl.MarketplaceAdapterErrorType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScraperEnvioSeguroTest {
    private static final String PAGINA_DE_LANCE =
        "<div class='bid'><h2 class='title'>Enviar proposta</h2><a id='btnConcluirEnvioProposta'></a></div>";
    private final ScraperHttpClient http = mock(ScraperHttpClient.class);
    private final ScraperServiceImpl scraper = new ScraperServiceImpl(null, new FreelasConfig(), new ObjectMapper());

    ScraperEnvioSeguroTest() {
        ReflectionTestUtils.setField(scraper, "httpClient", http);
    }

    @Test
    void distingueTimeoutDeConexaoRecusada() throws Exception {
        when(http.postJson(any(), any(), any())).thenThrow(new HttpTimeoutException("timeout"))
            .thenThrow(new ConnectException());
        for (var tipo : new MarketplaceAdapterErrorType[]{ENVIO_INCERTO, FALHA_REDE}) {
            assertEquals(tipo, assertThrows(MarketplaceAdapterException.class,
                () -> scraper.enviarPergunta(1L, "oi")).getType());
        }
    }

    @Test
    void arredondaAntesDeEnviar() throws Exception {
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(302);
        when(http.postJson(any(), any(), any())).thenReturn(resposta);
        when(http.get(any(), any())).thenReturn(PAGINA_DE_LANCE,
            PAGINA_DE_LANCE.replace("Enviar proposta", "Melhorar proposta"));
        var proposta = Proposta.builder().valorProposto(new BigDecimal("366.665")).build();
        assertSame(proposta, scraper.enviarProposta(Projeto.builder().id(1L).build(), proposta));
        verify(http).postJson(any(), contains("\"oferta\":\"366.67\""), any());
    }

    @Test
    void rejeitaLoginETrataRespostaPerdida() throws Exception {
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.body()).thenReturn("<form action='/login'></form>", "ilegivel");
        when(http.postForm(any(), any(), any())).thenReturn(resposta);
        for (var tipo : new MarketplaceAdapterErrorType[]{FALHA_AUTENTICACAO, ENVIO_INCERTO}) {
            assertEquals(tipo, assertThrows(MarketplaceAdapterException.class,
                () -> scraper.enviarMensagemConversa(1L, "oi")).getType());
        }
    }

    @Test
    void preservaDestinoEIncertezaDoProcesso() throws Exception {
        var java = mock(HttpClient.class);
        HttpResponse<String> desafio = mock(HttpResponse.class);
        when(desafio.statusCode()).thenReturn(403);
        when(desafio.body()).thenReturn("Just a moment");
        when(java.send(any(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(desafio);
        var cliente = new ScraperHttpClient(mock(AutenticacaoService.class), new FreelasConfig(),
            new ObjectMapper(), "teste", "teste");
        ReflectionTestUtils.setField(cliente, "httpClient", java);
        ReflectionTestUtils.setField(scraper, "httpClient", cliente);
        try (var processo = mockStatic(PythonHttpProcess.class)) {
            processo.when(() -> PythonHttpProcess.run(anyList(), any(), any())).thenReturn(
                "{\"status\":302,\"body_base64\":\"\",\"location\":\"../entrar\"}",
                "{\"status\":0,\"antes_do_envio\":true}",
                "{\"status\":0}",
                "{\"status\":503,\"body_base64\":\"\"}",
                "{\"status\":302,\"body_base64\":\"\"}").thenThrow(new TimeoutException());
            for (var tipo : new MarketplaceAdapterErrorType[]{FALHA_AUTENTICACAO, FALHA_REDE,
                    ENVIO_INCERTO, ENVIO_INCERTO}) {
                assertEquals(tipo, assertThrows(MarketplaceAdapterException.class,
                    () -> scraper.cancelarProposta(1L)).getType());
            }
            assertTrue(scraper.cancelarProposta(1L));
            assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
                () -> scraper.cancelarProposta(1L)).getType());
            assertEquals(FALHA_REDE, assertThrows(MarketplaceAdapterException.class,
                () -> cliente.get("https://example.org", "https://example.org")).getType());
        }
    }
}
