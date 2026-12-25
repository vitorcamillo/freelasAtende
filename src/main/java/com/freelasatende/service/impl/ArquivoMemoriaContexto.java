package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class ArquivoMemoriaContexto {
    static final Object LOCK = new Object();

    private ArquivoMemoriaContexto() {
    }

    static ObjectNode ler(Path arquivo, ObjectMapper mapper) throws IOException {
        var node = mapper.readTree(Files.readString(arquivo, StandardCharsets.UTF_8));
        if (!(node instanceof ObjectNode root)) {
            throw new IOException("Memoria nao e objeto JSON");
        }
        if (root.has("ultima_edicao_manual") && !root.has("regras_manuais")) {
            root.put("regras_manuais", root.path("regras_consolidadas").asText(""));
            root.remove("regras_consolidadas");
        }
        return root;
    }

    static ObjectNode lerOuCriar(Path arquivo, ObjectMapper mapper) throws IOException {
        if (Files.notExists(arquivo)) {
            return mapper.createObjectNode().put("versao", "1.0");
        }
        try {
            return ler(arquivo, mapper);
        } catch (IOException e) {
            Files.copy(arquivo, arquivo.resolveSibling(arquivo.getFileName() + ".corrompido-" + System.currentTimeMillis()));
            ObjectNode root = mapper.createObjectNode().put("versao", "1.0");
            root.putArray("alertas_memoria").add("Memoria anterior estava corrompida e foi preservada em backup.");
            return root;
        }
    }

    static void gravar(Path arquivo, ObjectMapper mapper, ObjectNode root) throws IOException {
        Path pasta = arquivo.toAbsolutePath().getParent();
        Files.createDirectories(pasta);
        Path temp = Files.createTempFile(pasta, "memoria-", ".tmp");
        try {
            Files.writeString(temp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root), StandardCharsets.UTF_8);
            try {
                Files.move(temp, arquivo, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, arquivo, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
