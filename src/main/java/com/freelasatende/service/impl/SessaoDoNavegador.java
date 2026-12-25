package com.freelasatende.service.impl;

import java.io.IOException;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class SessaoDoNavegador {
    private SessaoDoNavegador() {}

    static boolean urlDaPlataforma(String url, String dominio) {
        if (url == null || dominio == null || dominio.isBlank()) return false;
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                && uri.getHost() != null && pertence(uri.getHost(), dominio);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean pertence(String host, String dominio) {
        return host.equalsIgnoreCase(dominio)
            || host.toLowerCase(Locale.ROOT).endsWith("." + dominio.toLowerCase(Locale.ROOT));
    }

    static Map<String, String> filtrar(List<Map<String, Object>> cookies, String dominio) {
        Map<String, String> mapa = new HashMap<>();
        for (var cookie : cookies) {
            if (cookie.get("domain") instanceof String host && pertence(host, dominio)
                    && cookie.get("name") instanceof String nome && !nome.isBlank()
                    && cookie.get("value") instanceof String valor && !valor.isBlank()) {
                mapa.put(nome, valor);
            }
        }
        return mapa;
    }

    static void gravarAtomico(Path destino, String conteudo) throws IOException {
        Path dir = Files.createDirectories(destino.toAbsolutePath().getParent());
        Path temp = Files.getFileStore(dir).supportsFileAttributeView("posix")
            ? Files.createTempFile(dir, ".sessao-", ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            : Files.createTempFile(dir, ".sessao-", ".tmp");
        try {
            Files.writeString(temp, conteudo);
            try {
                Files.move(temp, destino, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, destino, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
