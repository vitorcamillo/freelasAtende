package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.WorkanaConfig;
import com.freelasatende.service.interfaceServico.TelegramService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Cobre o que da para testar sem Chrome: heuristicas de desafio/captcha/sessao e a
 * gravacao atomica (e nao destrutiva) do arquivo de cookies da Workana.
 */
class WorkanaLoginDriverlessTest {

    @TempDir
    Path tempDir;

    @Test
    void pareceDesafioCloudflareDetectaTituloEPagina() {
        assertTrue(WorkanaLoginDriverless.pareceDesafioCloudflare(
            "Um momento…",
            ""));
        assertTrue(WorkanaLoginDriverless.pareceDesafioCloudflare(
            null,
            "<script src=\"https://challenges.cloudflare.com/turnstile/v0/api.js\"></script>"));
        assertFalse(WorkanaLoginDriverless.pareceDesafioCloudflare(
            "Workana - Login",
            "<form><input name=\"email\"></form>"));
        assertFalse(WorkanaLoginDriverless.pareceDesafioCloudflare(null, null));
    }

    @Test
    void pareceCaptchaDetectaRecaptchaESitekey() {
        assertTrue(WorkanaLoginDriverless.pareceCaptcha("<div class=\"g-recaptcha\"></div>"));
        assertTrue(WorkanaLoginDriverless.pareceCaptcha("<div data-sitekey=\"x\"></div>"));
        assertFalse(WorkanaLoginDriverless.pareceCaptcha("<form><input name=\"email\"></form>"));
        assertFalse(WorkanaLoginDriverless.pareceCaptcha(null));
    }

    @Test
    void autenticadoSoEmUrlWorkanaForaDaTelaDeLoginOuDesafio() {
        assertTrue(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages",
            "Mensagens",
            "<html></html>"));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/login",
            "Login",
            ""));
        assertFalse(WorkanaLoginDriverless.autenticado(null, "", ""));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://evil.example/messages",
            "Mensagens",
            ""));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages",
            "Just a moment...",
            ""));
        // Captcha em /messages nao conta como sessao valida (cookies nao sao gravados).
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages",
            "Mensagens",
            "<div class=\"g-recaptcha\" data-sitekey=\"x\"></div>"));
    }

    @Test
    void credenciaisAusentesRetornamFalseSemPegarLock() {
        WorkanaConfig config = new WorkanaConfig();
        config.setEmail("");
        config.setSenha("x");
        config.setCookiesArquivo(tempDir.resolve("workana-cookies.json").toString());
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);

        WorkanaLoginDriverless login = novoLogin(config, lock);

        assertFalse(login.executarLogin());
        verify(lock, never()).adquirir(any());
    }

    @Test
    void salvarCookiesFiltraVaziosEGravaArquivo() throws Exception {
        WorkanaConfig config = new WorkanaConfig();
        config.setEmail("u@example.com");
        config.setSenha("x");
        config.setCookiesArquivo(tempDir.resolve("workana-cookies.json").toString());
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);

        WorkanaLoginDriverless login = novoLogin(config, lock);

        assertTrue(login.salvarCookies(Map.of("sessid", "abc", "vazio", "")));
        assertEquals(
            Map.of("sessid", "abc"),
            WorkanaClientSupport.carregarCookies(config, new ObjectMapper()));

        try (Stream<Path> arquivos = Files.list(tempDir)) {
            assertTrue(arquivos.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void salvarCookiesVazioNaoDestroiArquivoAnterior() throws Exception {
        WorkanaConfig config = new WorkanaConfig();
        config.setEmail("u@example.com");
        config.setSenha("x");
        Path arquivo = tempDir.resolve("workana-cookies.json");
        config.setCookiesArquivo(arquivo.toString());
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);

        Files.writeString(arquivo, "{\"antigo\":\"1\"}");
        WorkanaLoginDriverless login = novoLogin(config, lock);

        assertFalse(login.salvarCookies(Map.of()));
        assertEquals(
            Map.of("antigo", "1"),
            WorkanaClientSupport.carregarCookies(config, new ObjectMapper()));
    }

    @SuppressWarnings("unchecked")
    private WorkanaLoginDriverless novoLogin(WorkanaConfig config, ChromeSessaoLock lock) {
        ObjectProvider<TelegramService> telegramProvider = mock(ObjectProvider.class);
        return new WorkanaLoginDriverless(
            config,
            new ObjectMapper(),
            mock(MfaCodeInbox.class),
            telegramProvider,
            mock(GmailOtpReader.class),
            lock
        );
    }
}
