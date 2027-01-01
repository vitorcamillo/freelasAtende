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
    void soMensagemNovaNaConversaConfirmaEnvioDuvidoso() throws Exception {
        var config = new WorkanaConfig();
        var vazia = new ObjectMapper().readTree("{\"messages\":[]}");
        var semLista = new ObjectMapper().readTree("{}");
        var listaNula = new ObjectMapper().readTree("{\"messages\":null}");
        var minha = new ObjectMapper().readTree("{\"messages\":[{\"id\":7,\"classes\":\"self\",\"content\":\"Bom dia\"}]}");
        var cliente = new ObjectMapper().readTree("{\"messages\":[{\"id\":7,\"classes\":\"other\",\"content\":\"Bom dia\"}]}");
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(302);
        WorkanaClientSupport.confirmarEnvio(config, "p", "/f", resposta, "Bom  dia", vazia, () -> minha);
        var casos = List.<org.junit.jupiter.api.function.Executable>of(
            () -> WorkanaClientSupport.confirmarEnvio(config, "p", "/f", resposta, "Bom dia", minha, () -> minha),
            // Leitura prévia sem lista de mensagens não prova que a mensagem é nova.
            () -> WorkanaClientSupport.confirmarEnvio(config, "p", "/f", resposta, "Bom dia", semLista, () -> minha),
            () -> WorkanaClientSupport.confirmarEnvio(config, "p", "/f", resposta, "Bom dia", listaNula, () -> minha),
            () -> WorkanaClientSupport.confirmarEnvio(config, "p", "/f", resposta, "Bom dia", vazia, () -> cliente),
            () -> WorkanaClientSupport.confirmarEnvio(config, "p", "/f", resposta, "Outra", vazia, () -> minha),
            () -> WorkanaClientSupport.confirmarEnvio(config, "p", "/f", resposta, "Bom dia", vazia,
                () -> { throw new java.io.IOException("leitura"); }));
        for (var caso : casos) assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class, caso).getType());
        when(resposta.statusCode()).thenReturn(500);
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class, () -> WorkanaClientSupport
            .confirmarEnvio(config, "p", "/f", resposta, "Bom dia", vazia, () -> minha)).getType());
    }

    @Test
    void perguntaQueVoltaParaAPropriaRotaSoEConfirmadaPorMensagemNova(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path pasta) throws Exception {
        String antiga = "{\"id\":7,\"classes\":\"self\",\"content\":\"Bom dia\"}";
        String nova = "{\"id\":8,\"classes\":\"self\",\"content\":\"Bom dia\"}";
        // Conversa inexistente antes do POST, texto repetido com id novo, só o texto antigo e leitura prévia com falha.
        assertTrue(perguntar(pasta, 404, "", nova));
        assertTrue(perguntar(pasta, 200, antiga, antiga + "," + nova));
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> perguntar(pasta, 200, antiga, antiga)).getType());
        assertEquals(ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> perguntar(pasta, 500, "", antiga)).getType());
    }

    private static boolean perguntar(java.nio.file.Path pasta, int statusAntes, String antes, String depois)
            throws Exception {
        String rota = "/messages/index/projeto/worker";
        var posts = new java.util.concurrent.atomic.AtomicInteger();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/messages/bid/projeto/", e -> WorkanaClientTestSupport.responder(e, 200,
            "<form action='" + rota + "'><textarea name='message[content]'></textarea></form>"));
        server.createContext(rota, e -> {
            if (!"POST".equals(e.getRequestMethod())) {
                WorkanaClientTestSupport.responder(e, 404, "ausente");
                return;
            }
            posts.incrementAndGet();
            e.getResponseHeaders().add("Location", rota);
            WorkanaClientTestSupport.responder(e, 302, "ok");
        });
        server.createContext("/inbox/projeto/worker", e -> WorkanaClientTestSupport.responder(e,
            posts.get() == 0 ? statusAntes : 200, "<inbox :initial='{\"messageIndexData\":{\"messages\":["
                + (posts.get() == 0 ? antes : depois) + "]}}'></inbox>"));
        server.start();
        try {
            var config = WorkanaClientTestSupport.configFor(server,
                java.nio.file.Files.writeString(pasta.resolve("c.json"), "{\"s\":\"1\"}"));
            config.setWorkerSlug("worker");
            return WorkanaClientTestSupport.client(config).enviarPergunta("projeto", "Bom dia");
        } finally {
            server.stop(0);
            assertEquals(1, posts.get());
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
