package com.freelasatende.service.impl;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.freelasatende.service.impl.WorkanaClientTestSupport.client;
import static com.freelasatende.service.impl.WorkanaClientTestSupport.configFor;
import static com.freelasatende.service.impl.WorkanaClientTestSupport.responder;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Classificacao do erro HTTP de /roaster/search/: sessao recusada x falha de rede. */
class WorkanaClientInboxErroTest {

    @TempDir
    Path tempDir;

    private HttpServer server;

    @AfterEach
    void pararServidor() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void inboxComHttp403ViraFalhaDeAutenticacao() throws Exception {
        assertEquals(MarketplaceAdapterErrorType.FALHA_AUTENTICACAO, erroInboxComStatus(403).getType());
    }

    @Test
    void inboxComHttp401ViraFalhaDeAutenticacao() throws Exception {
        assertEquals(MarketplaceAdapterErrorType.FALHA_AUTENTICACAO, erroInboxComStatus(401).getType());
    }

    @Test
    void inboxComHttp5xxContinuaFalhaDeRede() throws Exception {
        MarketplaceAdapterException exception = erroInboxComStatus(502);
        assertEquals(MarketplaceAdapterErrorType.FALHA_REDE, exception.getType());
        assertTrue(exception.getMessage().contains("HTTP 502"));
    }

    @Test
    void sessaoRecusadaNaInboxEReconhecidaComoSessaoWorkanaInvalida() throws Exception {
        assertTrue(MarketplaceSessionFailure.isSessaoWorkanaInvalida(erroInboxComStatus(403)));
    }

    private MarketplaceAdapterException erroInboxComStatus(int status) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/roaster/search/", exchange -> responder(exchange, status, ""));
        server.start();
        Path cookies = tempDir.resolve("workana-cookies.json");
        Files.writeString(cookies, """
            {"_workana_session": "sessao"}
            """);
        WorkanaClient client = client(configFor(server, cookies));
        return assertThrows(MarketplaceAdapterException.class, client::listarConversasInbox);
    }
}
