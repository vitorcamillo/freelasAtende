package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.TelegramConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TelegramNotificacaoLongaTest {
    @Test
    void cortaAntesDoEmojiSemMarkdownEComAviso() throws Exception {
        TelegramConfig config = mock(TelegramConfig.class);
        when(config.getBotToken()).thenReturn(" teste ");
        when(config.getChatId()).thenReturn("1");
        ObjectMapper mapper = spy(new ObjectMapper());
        var service = new TelegramServiceImpl(config, mapper);
        HttpClient client = mock(HttpClient.class);
        ReflectionTestUtils.setField(service, "httpClient", client);
        HttpResponse<String> resposta = mock(HttpResponse.class);
        when(resposta.statusCode()).thenReturn(200);
        when(resposta.body()).thenReturn("{}");
        when(client.send(any(HttpRequest.class), org.mockito.ArgumentMatchers
            .<HttpResponse.BodyHandler<String>>any())).thenReturn(resposta);

        String aviso = "\n[Mensagem cortada]";
        String inicio = "*".repeat(4096 - aviso.length() - 1);
        assertTrue(service.notificarComConfirmacao(inicio + "😀" + "x".repeat(40)));
        var corpo = ArgumentCaptor.forClass(JsonNode.class);
        verify(mapper).writeValueAsString(corpo.capture());
        assertEquals(inicio + aviso, corpo.getValue().path("text").asText());
        assertFalse(corpo.getValue().has("parse_mode"));
    }
}
