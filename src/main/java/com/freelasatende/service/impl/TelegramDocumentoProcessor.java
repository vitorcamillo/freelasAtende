package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
public class TelegramDocumentoProcessor {
    private final TelegramArquivoClient cliente;
    private final WhatsappAprendizadoService aprendizado;
    private final TelegramServiceImpl telegram;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(5), tarefa -> {
            Thread thread = new Thread(tarefa, "telegram-conversa");
            thread.setDaemon(true);
            return thread;
        });

    public void processarDocumento(JsonNode documento, String legenda) {
        String nome = documento.path("file_name").asText("");
        if (!WhatsappArquivoLeitor.aceita(nome) || documento.path("file_size").asLong() > WhatsappArquivoLeitor.LIMITE) {
            avisar("Envie a conversa em .txt ou .zip de até 20 MB, sem mídia.");
            return;
        }
        String id = documento.path("file_id").asText("");
        try {
            executor.execute(() -> {
                avisar("Recebi a conversa. Vou estudar...");
                try {
                    avisar(aprendizado.estudar(nome, cliente.baixar(id), legenda));
                } catch (IllegalArgumentException e) {
                    // Mensagens fixas do leitor de arquivo, sem conteudo da conversa.
                    avisar(e.getMessage());
                } catch (Exception e) {
                    avisar("Não consegui baixar ou estudar a conversa. Reenvie a exportação sem mídia.");
                }
            });
        } catch (RejectedExecutionException e) {
            avisar("A fila está cheia. Reenvie a conversa mais tarde.");
        }
    }

    private void avisar(String mensagem) {
        try {
            telegram.enviarMensagemChat(mensagem);
        } catch (RuntimeException ignorada) {
            // Falha de notificacao nao deve interromper o polling nem repetir o estudo.
        }
    }

    @PreDestroy
    void encerrar() {
        executor.shutdownNow();
    }
}
