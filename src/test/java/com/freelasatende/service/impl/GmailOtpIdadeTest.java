package com.freelasatende.service.impl;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GmailOtpIdadeTest {
    @Test
    @SuppressWarnings("unchecked")
    void ignoraMensagensAntigasOuAnterioresAoLogin() throws Exception {
        var leitor = new GmailOtpReader();
        var cliente = mock(HttpClient.class);
        ReflectionTestUtils.setField(leitor, "httpClient", cliente);
        ReflectionTestUtils.setField(leitor, "accessTokenCache", "teste");
        ReflectionTestUtils.setField(leitor, "accessTokenExpira", Long.MAX_VALUE);
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(cliente.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(resposta);
        long inicio = System.currentTimeMillis() - 30_000;
        String lista = "{\"threads\":[{\"id\":\"t\"}]}";
        when(resposta.body()).thenReturn(lista, mensagem(inicio - 120_000), lista, mensagem(inicio - 1),
            lista, mensagem(inicio), lista, mensagem(0));
        assertNull(leitor.buscarCodigo("teste", 1));
        assertNull(leitor.buscarCodigo("teste", 15, inicio));
        assertNotNull(leitor.buscarCodigo("teste", 15, inicio));
        assertNull(leitor.buscarCodigo("teste", 15));
    }

    private String mensagem(long data) {
        return "{\"messages\":[{\"internalDate\":\"" + data + "\",\"snippet\":\"123456\"}]}";
    }
}
