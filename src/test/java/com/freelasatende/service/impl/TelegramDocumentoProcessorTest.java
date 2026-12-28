package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class TelegramDocumentoProcessorTest {
    private final TelegramServiceImpl telegram = mock(TelegramServiceImpl.class);
    private final TelegramArquivoClient cliente = mock(TelegramArquivoClient.class);
    private final WhatsappAprendizadoService estudo = mock(WhatsappAprendizadoService.class);
    private final TelegramDocumentoProcessor processor = new TelegramDocumentoProcessor(cliente, estudo, telegram);

    @AfterEach
    void encerrar() {
        processor.encerrar();
    }

    @Test
    void recusaAntesDeBaixar() {
        var doc = new ObjectMapper().createObjectNode().put("file_name", "arquivo.pdf");
        processor.processarDocumento(doc, "");
        processor.processarDocumento(doc.put("file_name", "a.txt").put("file_size", 21000000), "");
        verifyNoInteractions(cliente, estudo);
        verify(telegram, times(2)).enviarMensagemChat(contains("20 MB"));
    }

    @Test
    void explicaProblemaDoArquivo() {
        when(cliente.baixar("x")).thenReturn(new byte[] {1});
        when(estudo.estudar(any(), any(), any())).thenThrow(new IllegalArgumentException("Arquivo ZIP inválido."));
        processor.processarDocumento(new ObjectMapper().createObjectNode()
            .put("file_name", "a.zip").put("file_id", "x"), "Lua");
        verify(telegram, timeout(3000)).enviarMensagemChat("Arquivo ZIP inválido.");
    }

    @Test
    void falhaNaoRevelaToken() {
        when(cliente.baixar("x")).thenThrow(new IllegalStateException("segredo-ficticio"));
        processor.processarDocumento(new ObjectMapper().createObjectNode()
            .put("file_name", "a.txt").put("file_id", "x"), "Lua");
        verify(telegram, timeout(3000)).enviarMensagemChat(contains("Não consegui"));
        verify(telegram, never()).enviarMensagemChat(contains("segredo-ficticio"));
        verifyNoInteractions(estudo);
    }
}
