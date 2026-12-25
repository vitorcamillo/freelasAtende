package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelancerBrConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class FreelancerBrSessaoExpiradaNoEnvioTest {
    private final FreelancerBrHttp http = mock(FreelancerBrHttp.class);
    private final FreelancerBrClient client = new FreelancerBrClient(new FreelancerBrConfig(), new ObjectMapper(), http);

    private boolean enviar(FreelancerBrHttp.Resposta resposta) {
        when(http.getJson(anyString(), anyString()))
            .thenReturn(new FreelancerBrHttp.Resposta(200, "", "{\"token\":\"teste\"}"));
        when(http.postForm(anyString(), anyString(), anyString())).thenReturn(resposta);
        return client.enviarInteresseNativo("abc", "Ola");
    }

    @Test
    void rejeitaLoginEDesafio() {
        for (var resposta : java.util.List.of(
            new FreelancerBrHttp.Resposta(200, "/login", ""),
            new FreelancerBrHttp.Resposta(200, "/", "Conecte-se"),
            new FreelancerBrHttp.Resposta(200, "/", "<title>Just a moment</title>"),
            new FreelancerBrHttp.Resposta(302, "/", "", "/login?next=/"),
            new FreelancerBrHttp.Resposta(302, "/", "", "entrar"),
            new FreelancerBrHttp.Resposta(302, "/", "", "https://example.org/desafio"),
            new FreelancerBrHttp.Resposta(403, "/", ""))) {
            assertEquals(MarketplaceAdapterErrorType.FALHA_AUTENTICACAO,
                assertThrows(MarketplaceAdapterException.class, () -> enviar(resposta)).getType());
        }
    }

    @Test
    void distingueRedirectNormalDeFalhaDoServidor() {
        assertTrue(enviar(new FreelancerBrHttp.Resposta(302, "/", "", "/projetos/abc")));
        assertEquals(MarketplaceAdapterErrorType.ENVIO_INCERTO, assertThrows(MarketplaceAdapterException.class,
            () -> enviar(new FreelancerBrHttp.Resposta(503, "/", ""))).getType());
    }
}
