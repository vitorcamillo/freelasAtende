package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.WorkanaConfig;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.http.*;
import java.util.List;
import java.util.Map;

import static com.freelasatende.service.impl.MarketplaceAdapterErrorType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkanaEnvioSessaoExpiradaTest {
    @Test
    void redirecionamentoExigeConversaDoProjeto() {
        var config = new WorkanaConfig();
        config.setWorkerSlug("worker");
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.uri()).thenReturn(java.net.URI.create(config.getUrlBase() + "/messages/index/teste/worker"));
        for (int status : List.of(302, 303)) {
            when(resposta.statusCode()).thenReturn(status);
            for (String destino : List.of("", "/messages/bid/teste/?tab=bid", "/messages/index/teste/worker",
                    "https://outro.org/inbox/teste/worker", "/inbox/outro/worker", ":// inválida")) {
                when(resposta.headers()).thenReturn(HttpHeaders.of(destino.isEmpty() ? Map.of()
                    : Map.of("Location", List.of(destino)), (a,b) -> true));
                assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
                    () -> WorkanaClientSupport.verificarEnvio(config, "teste", "/messages/bid/teste/", resposta)).getType());
            }
            when(resposta.headers()).thenReturn(HttpHeaders.of(Map.of("Location", List.of("/inbox/teste/worker")), (a,b) -> true));
            WorkanaClientSupport.verificarEnvio(config, "teste", "/messages/bid/teste/", resposta);
            assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
                () -> WorkanaClientSupport.verificarEnvio(config, "teste", "/inbox/teste/worker", resposta)).getType());
        }
    }

    @Test
    void diferenciaLoginTimeoutEFalhaDoFormulario() throws Exception {
        var config = new WorkanaConfig();
        var mapper = new ObjectMapper();
        var cliente = new WorkanaProposalClient(config, mapper);
        var http = mock(HttpClient.class);
        ReflectionTestUtils.setField(cliente, "httpClient", http);
        HttpResponse<String> pagina = mock(HttpResponse.class);
        when(pagina.statusCode()).thenReturn(200);
        // Pagina logada comum: script da Cloudflare e formulario de senha escondido nao significam login.
        when(pagina.body()).thenReturn("<title>Proposta</title><script src='/cdn-cgi/challenge-platform/x.js'></script>"
            + "<div hidden><input type=password></div><form action='/bid'><input name=amount><input name=period></form>");
        HttpResponse<String> login = mock(HttpResponse.class);
        when(login.statusCode()).thenReturn(302);
        when(login.headers()).thenReturn(HttpHeaders.of(Map.of("Location", List.of("/login")), (a,b) -> true));
        when(http.send(any(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
            .thenReturn(pagina, login, pagina).thenThrow(new HttpTimeoutException("timeout"));
        var projeto = Projeto.builder().urlProjeto("https://example.org/job/teste").build();
        var proposta = Proposta.builder().valorProposto(BigDecimal.TEN).mensagem("oi").build();
        try (var suporte = mockStatic(WorkanaClientSupport.class, chamada ->
                chamada.getMethod().getName().equals("carregarCookies") ? Map.of("teste", "1") : chamada.callRealMethod())) {
            for (var tipo : new MarketplaceAdapterErrorType[]{FALHA_AUTENTICACAO, ENVIO_INCERTO, FALHA_REDE}) {
                assertEquals(tipo, assertThrows(MarketplaceAdapterException.class,
                    () -> cliente.enviar(projeto, proposta)).getType());
            }
        }
    }
}
