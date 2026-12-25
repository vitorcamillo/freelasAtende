package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CookiesInvalidosNaoSobrescrevemTest {
    @TempDir Path dir;

    @Test
    void rejeitaEntradaInvalidaEPreservaArquivo() throws Exception {
        var service = new AutenticacaoServiceImpl(null, new ObjectMapper(), null);
        Path arquivo = dir.resolve("cookies.json");
        ReflectionTestUtils.setField(service, "arquivoCookies", arquivo.toString());
        Files.writeString(arquivo, "{}");
        for (String json : new String[]{"{", "{}", "null", "[]", "{\"a\":\" \"}", "{\"a\":1}", "{\"a\":\"x\"} {}"}) {
            assertThrows(IllegalArgumentException.class, () -> service.carregarCookiesJson(json));
            assertEquals("{}", Files.readString(arquivo));
        }
        service.carregarCookiesJson("{\"a\":\"x\"}");
        assertTrue(Files.readString(arquivo).contains("\"x\""));
        try (var arquivos = Files.list(dir)) {
            assertEquals(2, arquivos.count(), "arquivo novo e a copia do anterior, sem temporarios");
        }
    }
}
