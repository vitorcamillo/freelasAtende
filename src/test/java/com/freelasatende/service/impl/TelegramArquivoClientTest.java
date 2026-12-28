package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.TelegramConfig;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class TelegramArquivoClientTest {
    private HttpServer servidor;
    private TelegramArquivoClient cliente;
    private final AtomicReference<String> consulta = new AtomicReference<>();

    @BeforeEach
    void iniciar() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var config = new TelegramConfig();
        config.setBotToken("ficticio");
        cliente = new TelegramArquivoClient(config, new ObjectMapper());
        ReflectionTestUtils.setField(cliente, "baseUrl", "http://127.0.0.1:" + servidor.getAddress().getPort());
        servidor.start();
    }

    private void rota(String caminho, int status, String resposta) {
        servidor.createContext(caminho, troca -> {
            try (troca) {
                if (caminho.endsWith("getFile")) consulta.set(troca.getRequestURI().getRawQuery());
                byte[] bytes = resposta.getBytes(UTF_8);
                troca.sendResponseHeaders(status, bytes.length);
                troca.getResponseBody().write(bytes);
            }
        });
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    @Test
    void baixaComIdCodificado() {
        rota("/botficticio/getFile", 200, """
            {"ok":true,"result":{"file_path":"docs/a.txt"}}
            """);
        rota("/file/botficticio/docs/a.txt", 200, "conversa");
        assertArrayEquals("conversa".getBytes(UTF_8), cliente.baixar("a&b+c"));
        assertEquals("file_id=a%26b%2Bc", consulta.get());
    }

    @Test
    void erroHttpSemUrlNemToken() {
        rota("/botficticio/getFile", 403, "ficticio");
        var erro = assertThrows(IllegalStateException.class, () -> cliente.baixar("x"));
        assertFalse(erro.getMessage().contains("ficticio"));
        assertFalse(erro.getMessage().contains("http"));
        assertNull(erro.getCause());
    }

    @Test
    void rejeitaCaminhoInvalido() {
        rota("/botficticio/getFile", 200, """
            {"ok":true,"result":{"file_path":"docs/../a.txt"}}
            """);
        rota("/", 200, "indevido");
        assertThrows(IllegalStateException.class, () -> cliente.baixar("x"));
    }
}
