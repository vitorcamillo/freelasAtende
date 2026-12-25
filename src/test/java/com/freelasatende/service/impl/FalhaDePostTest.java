package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelancerBrConfig;
import org.junit.jupiter.api.Test;

import com.freelasatende.config.FreelancerConfig;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.http.HttpClient;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.util.concurrent.TimeoutException;

import static com.freelasatende.model.enums.PlataformaFreela.FREELANCER;
import static com.freelasatende.service.impl.MarketplaceAdapterErrorType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FalhaDePostTest {
    @Test
    void distingueFalhaDeConexaoDeRespostaPerdida() {
        for (Exception erro : java.util.List.of(new ConnectException(), new UnresolvedAddressException(),
            new HttpConnectTimeoutException("conexao"))) {
            assertEquals(FALHA_REDE, FalhaDePost.transporte(FREELANCER, true, erro).getType());
        }
        for (Exception erro : java.util.List.of(new SocketException("reset"), new HttpTimeoutException("timeout"))) {
            assertEquals(ENVIO_INCERTO, FalhaDePost.transporte(FREELANCER, true, erro).getType());
            assertEquals(FALHA_REDE, FalhaDePost.transporte(FREELANCER, false, erro).getType());
        }
    }

    @Test
    void timeoutNaConversaNaoPermiteReenvio() throws Exception {
        var config = mock(FreelancerConfig.class);
        when(config.getUrlBase()).thenReturn("https://example.org");
        when(config.getCookiesArquivo()).thenReturn("");
        when(config.getOauthToken()).thenReturn("teste");
        when(config.getUserAgent()).thenReturn("teste");
        var client = new FreelancerClient(config, new ObjectMapper());
        var http = mock(HttpClient.class);
        ReflectionTestUtils.setField(client, "httpClient", http);
        when(http.send(any(), any())).thenThrow(new HttpTimeoutException("timeout"));
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> client.enviarMensagemConversa(1L, "Ola")).getType());
    }

    @Test
    void preservaInterrupcao() {
        try {
            assertEquals(ENVIO_INCERTO, FalhaDePost.transporte(FREELANCER, true, new InterruptedException()).getType());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void transportePythonSoPermiteReenvioComCerteza() {
        var config = mock(FreelancerBrConfig.class);
        when(config.getCookiesArquivo()).thenReturn("inexistente/teste");
        when(config.getUserAgent()).thenReturn("teste");
        when(config.getHttpScript()).thenReturn("teste");
        var http = new FreelancerBrHttp(config, new ObjectMapper());
        try (var processo = mockStatic(PythonHttpProcess.class)) {
            processo.when(() -> PythonHttpProcess.run(anyList(), nullable(String.class), any()))
                .thenReturn("{\"status\":0,\"antes_do_envio\":true}", "{\"status\":0}",
                    "{\"status\":0,\"antes_do_envio\":false}", "")
                .thenThrow(new TimeoutException());
            for (var tipo : java.util.List.of(FALHA_REDE, ENVIO_INCERTO, ENVIO_INCERTO, ENVIO_INCERTO, ENVIO_INCERTO)) {
                assertEquals(tipo, assertThrows(MarketplaceAdapterException.class,
                    () -> http.postForm("/", "", "/")).getType());
            }
            assertEquals(FALHA_REDE, assertThrows(MarketplaceAdapterException.class,
                () -> http.getJson("/", "/")).getType());
        }
    }
}
