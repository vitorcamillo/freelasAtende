package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.IaConfig;
import com.freelasatende.service.interfaceServico.IaProvider.IaProviderException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OpenAiSemRespostaUtilTest {
    private final HttpClient cliente = mock(HttpClient.class);

    private OpenAiCompatibleProvider provedor() {
        IaConfig config = new IaConfig();
        config.setBaseUrl("https://example.invalid");
        config.setModel("principal");
        config.setFallbackModels("alternativo");
        config.setSecondaryModels("");
        config.setTertiaryModels("");
        var provider = new OpenAiCompatibleProvider(config, new ObjectMapper());
        ReflectionTestUtils.setField(provider, "httpClient", cliente);
        return provider;
    }

    @SuppressWarnings("unchecked")
    private CompletableFuture<HttpResponse<String>> resposta(int status, String corpo) {
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(status);
        when(resposta.body()).thenReturn(corpo);
        return CompletableFuture.completedFuture(resposta);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"choices\":[]}", "{\"error\":{},\"choices\":[{\"message\":{\"content\":\"NAO\"}}]}"})
    void tentaAlternativo(String corpo) throws Exception {
        var erro = resposta(200, corpo);
        var ok = resposta(200, "{\"choices\":[{\"message\":{\"content\":\"SIM\"}}]}");
        when(cliente.<String>sendAsync(any(), any())).thenReturn(erro).thenReturn(ok);
        assertEquals("SIM", provedor().enviar("projeto", 50));
    }

    @Test
    void esgotaCadeiaComModeloRemovido() {
        var erro = resposta(404, "model not found");
        when(cliente.<String>sendAsync(any(), any())).thenReturn(erro);
        var provider = provedor();
        var falha = assertThrows(IaProviderException.class, () -> provider.enviar("projeto", 50));
        assertTrue(falha.isRetriable());
        verify(cliente, times(2)).sendAsync(any(), any());
    }
}
