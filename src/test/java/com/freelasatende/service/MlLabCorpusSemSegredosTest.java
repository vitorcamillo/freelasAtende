package com.freelasatende.service;

import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.service.impl.MlLabCorpusService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MlLabCorpusSemSegredosTest {
    @Test
    void filtraAntesDaLeituraEMascaraJsonNasDuasOrdens(@TempDir Path raiz) throws Exception {
        Path pasta = Files.createDirectories(raiz.resolve("data/ml-lab/ingest"));
        for (String nome : List.of("CoOkies.json", "SESSION.txt", "sessao.md", "TOKEN.log", "secret.yml",
                "credential.json", "auth.json", "mfa_code.txt", "otp.txt", "senha.txt", "password.txt",
                "memoria-contexto.md", ".privado.md", "arquivo.pem", "arquivo.key")) {
            Files.writeString(pasta.resolve(nome), "excluido");
        }
        Files.createSymbolicLink(pasta.resolve("atalho.md"), pasta.resolve("CoOkies.json"));
        Files.writeString(pasta.resolve("guia.md"), """
            Documento permitido
            {"name":"JSESSIONID","value":"oculto1"}
            {"value":"oculto2","name":"sid"}
            {"password":"com espacos oculto3","cf_clearance":"oculto4"}
            {"sgcn":"oculto6","freelancer_live_session":"oculto7"}
            Bearer oculto5
            """ + "x".repeat(512) + "foraDoLimite");
        var service = new MlLabCorpusService(new OperationalSafetyPolicy());
        ReflectionTestUtils.setField(service, "sourceRoots", raiz.toString());
        ReflectionTestUtils.setField(service, "maxCorpusFiles", 50);
        ReflectionTestUtils.setField(service, "maxBytesPerFile", 512);
        String texto = String.join("\n", service.carregar().snippets());
        assertTrue(texto.contains("Documento permitido"));
        assertFalse(texto.contains("excluido"));
        assertFalse(texto.contains("oculto"));
        assertFalse(texto.contains("foraDoLimite"));
    }
}
