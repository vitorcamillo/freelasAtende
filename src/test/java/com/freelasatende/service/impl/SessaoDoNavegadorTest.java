package com.freelasatende.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SessaoDoNavegadorTest {
    @Test
    void exigeHttpsEHostDaPlataforma() {
        for (String url : new String[]{null, "", "about:blank", "chrome-error://chromewebdata/",
                "http://upwork.com", "https://upwork.com.exemplo.org", "https://falsoupwork.com",
                "https://exemplo.org/?upwork.com", "https://upwork.com@exemplo.org"}) {
            assertFalse(SessaoDoNavegador.urlDaPlataforma(url, "upwork.com"));
            assertFalse(UpworkLoginDriverless.jaAutenticado(url));
        }
        assertTrue(SessaoDoNavegador.urlDaPlataforma("https://upwork.com", "upwork.com"));
        assertTrue(SessaoDoNavegador.urlDaPlataforma("https://WWW.Upwork.com/", "upwork.com"));
    }

    @Test
    void filtraCookiesDoPerfil() {
        assertEquals(Map.of("a", "x"), SessaoDoNavegador.filtrar(List.of(
            Map.of("domain", ".upwork.com", "name", "a", "value", "x"),
            Map.of("domain", "upwork.com", "name", "b", "value", " "),
            Map.of("domain", "outro.org", "name", "c", "value", "y")), "upwork.com"));
    }

    @Test
    void substituiComPermissaoPrivada(@TempDir Path dir) throws Exception {
        Path arquivo = Files.createFile(dir.resolve("teste"));
        SessaoDoNavegador.gravarAtomico(arquivo, "novo");
        assertEquals("novo", Files.readString(arquivo));
        if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(arquivo)));
        }
    }
}
