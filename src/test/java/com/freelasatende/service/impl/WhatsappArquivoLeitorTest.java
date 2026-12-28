package com.freelasatende.service.impl;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class WhatsappArquivoLeitorTest {
    private byte[] zip(int extras, int tamanho) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (String nome : new String[]{"../fora.txt", "dir\\erro.txt", "raiz.txt", "outro.txt"}) {
                zip.putNextEntry(new ZipEntry(nome));
                zip.write(nome.getBytes(UTF_8));
            }
            for (int i = 0; i < extras; i++) {
                zip.putNextEntry(new ZipEntry("extra" + i));
                zip.write(new byte[tamanho]);
            }
        }
        return bytes.toByteArray();
    }

    @Test
    void primeiroTextoDaRaiz() throws Exception {
        assertEquals("raiz.txt", WhatsappArquivoLeitor.texto("a.ZIP", zip(0, 0)));
        assertThrows(IllegalArgumentException.class, () -> WhatsappArquivoLeitor.texto("a.pdf", new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> WhatsappArquivoLeitor.texto("a.txt", new byte[0]));
    }

    @Test
    void contaInclusiveEntradasIgnoradas() throws Exception {
        byte[] gigante = zip(1, WhatsappArquivoLeitor.LIMITE);
        byte[] muitos = zip(47, 0);
        assertThrows(IllegalArgumentException.class, () -> WhatsappArquivoLeitor.texto("a.zip", gigante));
        assertThrows(IllegalArgumentException.class, () -> WhatsappArquivoLeitor.texto("a.zip", muitos));
    }
}
