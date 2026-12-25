package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelancerBrConfig;
import org.junit.jupiter.api.Test;

import com.freelasatende.config.FreelancerConfig;
import org.springframework.test.util.ReflectionTestUtils;

import com.freelasatende.config.UpworkConfig;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.List;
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
    void classificaPrimeiraRespostaSemSeguirDestinoIndisponivelOuLogin() throws Exception {
        var config = mock(FreelancerConfig.class);
        when(config.getUrlBase()).thenReturn("https://example.org");
        when(config.getCookiesArquivo()).thenReturn("");
        when(config.getOauthToken()).thenReturn("teste");
        when(config.getUserAgent()).thenReturn("teste");
        var freelancer = new FreelancerClient(config, new ObjectMapper());
        var upwork = new UpworkClient(new UpworkConfig(), new ObjectMapper());
        var http = mock(HttpClient.class);
        ReflectionTestUtils.setField(freelancer, "httpClient", http);
        ReflectionTestUtils.setField(upwork, "httpClient", http);
        var proposta = new UpworkProposalClient(new UpworkConfig(), new ObjectMapper(), upwork);
        ReflectionTestUtils.setField(proposta, "httpClient", http);
        String mutation = (String) ReflectionTestUtils.getField(UpworkProposalClient.class, "MUTATION");
        when(http.followRedirects()).thenReturn(HttpClient.Redirect.NORMAL);
        assertEquals(HttpClient.Redirect.NEVER, RespostaEnvio.semRedirecionamento(http).followRedirects());
        when(http.followRedirects()).thenReturn(HttpClient.Redirect.NEVER);
        var resposta = mock(HttpResponse.class);
        doReturn(resposta).when(http).send(any(), any());
        when(resposta.statusCode()).thenReturn(302);
        for (String destino : List.of("https://indisponivel.invalid/", "/ab/account-security/login")) {
            when(resposta.headers()).thenReturn(HttpHeaders.of(Map.of("Location", List.of(destino)), (k,v) -> true));
            var esperado = destino.endsWith("login") ? FALHA_AUTENTICACAO : ENVIO_INCERTO;
            assertEquals(esperado, assertThrows(MarketplaceAdapterException.class,
                () -> ReflectionTestUtils.invokeMethod(proposta, "gql", "submitProposal", mutation,
                    Map.of(), Map.of(), "teste", "org")).getType());
            assertEquals(esperado, assertThrows(MarketplaceAdapterException.class,
                () -> freelancer.enviarMensagemConversa(1L, "Ola")).getType());
            assertEquals(esperado, assertThrows(MarketplaceAdapterException.class,
                () -> ReflectionTestUtils.invokeMethod(upwork, "postJsonAutorizado",
                    "https://www.upwork.com/stories", Map.of(), Map.of(), "teste", "org")).getType());
        }
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.headers()).thenReturn(HttpHeaders.of(Map.of(), (k,v) -> true));
        when(resposta.body()).thenReturn("<form action='/login'><input type='password'></form>");
        assertEquals(FALHA_AUTENTICACAO, assertThrows(MarketplaceAdapterException.class,
            () -> freelancer.enviarMensagemConversa(1L, "Ola")).getType());
        verify(http, times(7)).send(any(), any());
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
