package com.freelasatende.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.TelegramConfig;
import com.freelasatende.service.impl.MfaCodeInbox;
import com.freelasatende.service.impl.TelegramCommandHandler;
import com.freelasatende.service.impl.TelegramServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class TelegramUpdateComErroNaoTravaTest {
    private final TelegramServiceImpl telegram = mock(TelegramServiceImpl.class);
    private final MfaCodeInbox mfa = mock(MfaCodeInbox.class);
    @TempDir Path pasta;

    private TelegramCommandHandler preparar(String... textos) {
        TelegramConfig config = mock(TelegramConfig.class);
        when(config.getChatId()).thenReturn("1");
        var handler = new TelegramCommandHandler(telegram, config, null, null, null, null,
            null, null, null, null, null, mfa);
        ReflectionTestUtils.setField(handler, "arquivoOffsetTelegram", pasta.resolve("offset").toString());
        var lote = new ObjectMapper().createObjectNode();
        var result = lote.putArray("result");
        int id = 10;
        for (String texto : textos) {
            result.addObject().put("update_id", id++).putObject("message")
                .put("text", texto).putObject("chat").put("id", 1);
        }
        when(telegram.obterUpdates(0L)).thenReturn(lote);
        return handler;
    }

    @Test
    void terceiraFalhaLiberaProximoComandoNoMesmoLote() throws Exception {
        var handler = preparar("/falha", "/seguinte");
        doThrow(new IllegalStateException()).when(telegram).enviarNotificacao(contains("/falha"));
        handler.verificarComandos();
        handler.verificarComandos();
        verify(telegram, never()).enviarNotificacao(contains("/seguinte"));
        handler.verificarComandos();
        verify(telegram, times(3)).enviarNotificacao(contains("/falha"));
        verify(telegram).enviarNotificacao(contains("/seguinte"));
        assertEquals("12", Files.readString(pasta.resolve("offset")));
    }

    @Test
    void somenteCodigoInteiroVaiParaMfa() {
        var handler = preparar("/pendencias xyz1234", " 1234 ");
        when(mfa.aguardandoCodigo()).thenReturn(true);
        when(mfa.ofertarCodigo(anyString())).thenReturn(true);
        handler.verificarComandos();
        verify(mfa).ofertarCodigo("1234");
        verify(mfa, times(1)).ofertarCodigo(anyString());
        verify(telegram).enviarNotificacao(contains("WORKANA"));
    }
}
