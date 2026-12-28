package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.TelegramConfig;
import com.freelasatende.util.RedatorSegredos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@RequiredArgsConstructor
public class TelegramArquivoClient {
    private final TelegramConfig telegramConfig;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private String baseUrl = "https://api.telegram.org";

    public byte[] baixar(String fileId) {
        try {
            String bot = "/bot" + telegramConfig.getBotToken() + "/";
            var meta = mapper.readTree(obter(baseUrl + bot + "getFile?file_id=" + URLEncoder.encode(fileId, UTF_8)));
            String caminho = meta.path("result").path("file_path").asText("");
            if (!meta.path("ok").asBoolean() || !caminho.matches("[A-Za-z0-9_./-]+") || caminho.contains("..")) {
                throw new IOException();
            }
            return obter(baseUrl + "/file" + bot + caminho);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw falha();
        } catch (Exception e) {
            throw falha();
        }
    }

    private static IllegalStateException falha() {
        return new IllegalStateException(RedatorSegredos.mascarar("Não consegui baixar o arquivo do Telegram."));
    }

    private byte[] obter(String url) throws Exception {
        var pedido = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build();
        long fim = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        var resposta = http.send(pedido, HttpResponse.BodyHandlers.ofInputStream());
        try (var corpo = resposta.body()) {
            if (resposta.statusCode() != 200) throw new IOException();
            // O timeout de ofInputStream cobre apenas a chegada dos cabecalhos.
            return CompletableFuture.supplyAsync(() -> {
                try {
                    byte[] bytes = corpo.readNBytes(WhatsappArquivoLeitor.LIMITE + 1);
                    if (bytes.length > WhatsappArquivoLeitor.LIMITE) throw falha();
                    return bytes;
                } catch (IOException e) {
                    throw falha();
                }
            }).get(fim - System.nanoTime(), TimeUnit.NANOSECONDS);
        }
    }
}
