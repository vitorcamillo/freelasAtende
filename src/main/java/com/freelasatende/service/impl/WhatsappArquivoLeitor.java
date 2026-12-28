package com.freelasatende.service.impl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class WhatsappArquivoLeitor {
    static final int LIMITE = 20 * 1024 * 1024;

    private WhatsappArquivoLeitor() {}

    static boolean aceita(String nome) {
        String n = nome == null ? "" : nome.toLowerCase(Locale.ROOT);
        return n.endsWith(".txt") || n.endsWith(".zip");
    }

    public static String texto(String nomeArquivo, byte[] conteudo) {
        if (!aceita(nomeArquivo)) throw new IllegalArgumentException("Envie um arquivo .txt ou .zip.");
        if (conteudo == null || conteudo.length == 0) throw new IllegalArgumentException("Arquivo vazio.");
        verificar(conteudo.length);
        String texto = nomeArquivo.toLowerCase(Locale.ROOT).endsWith(".zip")
            ? extrair(conteudo) : new String(conteudo, StandardCharsets.UTF_8);
        if (texto.isBlank()) throw new IllegalArgumentException("A conversa está vazia.");
        return texto;
    }

    private static void verificar(int tamanho) {
        if (tamanho > LIMITE) throw new IllegalArgumentException("O arquivo excede 20 MB.");
    }

    private static String extrair(byte[] conteudo) {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(conteudo))) {
            ByteArrayOutputStream escolhido = null;
            byte[] buffer = new byte[8192];
            int entradas = 0;
            int total = 0;
            for (ZipEntry item; (item = proxima(zip)) != null;) {
                if (++entradas > 50) throw new IllegalArgumentException("O ZIP excede 50 entradas.");
                String nome = item.getName();
                boolean ler = escolhido == null && nome.toLowerCase(Locale.ROOT).endsWith(".txt")
                    && !nome.contains("/") && !nome.contains("\\") && !nome.contains(":") && !nome.contains("..");
                if (ler) escolhido = new ByteArrayOutputStream();
                for (int n; (n = zip.read(buffer)) != -1;) {
                    total += n;
                    verificar(total);
                    if (ler) escolhido.write(buffer, 0, n);
                }
            }
            if (escolhido == null) throw new IllegalArgumentException("Falta um .txt na raiz do ZIP.");
            return escolhido.toString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("Arquivo ZIP inválido.");
        }
    }

    private static ZipEntry proxima(ZipInputStream zip) throws IOException {
        try {
            return zip.getNextEntry();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Nome inválido no ZIP.");
        }
    }
}
