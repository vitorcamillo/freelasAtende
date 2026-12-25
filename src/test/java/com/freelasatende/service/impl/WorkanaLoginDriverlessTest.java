package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.WorkanaConfig;
import com.freelasatende.service.interfaceServico.TelegramService;
import io.github.selenium.javaDriverless.JavaDriverless;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cobre o que da para testar sem Chrome: heuristicas de desafio/captcha/sessao e a
 * gravacao atomica (e nao destrutiva) do arquivo de cookies da Workana.
 */
class WorkanaLoginDriverlessTest {

    private static final String LOGADO = "<html><a href=\"/logout\">Sair</a></html>";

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
        // Script de bot-management em pagina normal (medido no /login real) nao e desafio.
        assertFalse(WorkanaLoginDriverless.pareceDesafioCloudflare("Acesse sua Conta | Workana",
            "<form><input type=\"password\"></form>"
                + "<script src=\"/cdn-cgi/challenge-platform/scripts/jsd/main.js\"></script>"));
        assertTrue(WorkanaLoginDriverless.pareceDesafioCloudflare("Workana",
            "<script>window._cf_chl_opt={cType:'managed'};</script>"));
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
            LOGADO));
        // Sem evidencia positiva de sessao: vazio, erro ou formulario de senha.
        assertFalse(WorkanaLoginDriverless.autenticado("https://www.workana.com/messages", "Mensagens", ""));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages", "Erro 500", "<html><h1>Algo deu errado</h1></html>"));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages", "Entrar", "<input type=\"password\"><a href=\"/logout\">"));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages", "Entrar", "<input type=password><a href='/logout'>Sair</a>"));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages", "Mensagens", "<script>var logout=false;</script>"));
        assertFalse(WorkanaLoginDriverless.autenticado(
            "https://www.workana.com/messages", "Mensagens", "<p>logout</p>"));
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

    @Test
    void desafioCloudflareAbortaSemGravarCookies() throws Exception {
        Path arquivo = tempDir.resolve("workana-cookies.json");
        Files.writeString(arquivo, "{\"antigo\":\"1\"}");
        WorkanaConfig config = configComCookies(arquivo);
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);
        when(lock.adquirir(anyString())).thenReturn(true);
        JavaDriverless driver = navegador(
            "https://www.workana.com/login",
            "Just a moment...",
            "<div class=\"cf-turnstile\"></div>");

        assertFalse(loginCom(config, lock, driver).executarLogin());

        assertEquals(Map.of("antigo", "1"), WorkanaClientSupport.carregarCookies(config, new ObjectMapper()));
        verify(driver, never()).getCookies();
        verify(lock).liberar();
        verify(driver).quit();
    }

    @Test
    void captchaNoLoginAbortaSemGravarCookies() throws Exception {
        Path arquivo = tempDir.resolve("workana-cookies.json");
        Files.writeString(arquivo, "{\"antigo\":\"1\"}");
        WorkanaConfig config = configComCookies(arquivo);
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);
        when(lock.adquirir(anyString())).thenReturn(true);
        JavaDriverless driver = navegador(
            "https://www.workana.com/login",
            "Entrar",
            "<div class=\"g-recaptcha\"></div>");

        assertFalse(loginCom(config, lock, driver).executarLogin());

        assertEquals(Map.of("antigo", "1"), WorkanaClientSupport.carregarCookies(config, new ObjectMapper()));
        verify(driver, never()).getCookies();
        verify(lock).liberar();
        verify(driver).quit();
    }

    @Test
    void captchaEmMessagesAbortaSemGravarCookies() throws Exception {
        Path arquivo = tempDir.resolve("workana-cookies.json");
        Files.writeString(arquivo, "{\"antigo\":\"1\"}");
        WorkanaConfig config = configComCookies(arquivo);
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);
        when(lock.adquirir(anyString())).thenReturn(true);
        JavaDriverless driver = navegador(
            "https://www.workana.com/messages",
            "Mensagens",
            "<div class=\"g-recaptcha\"></div>" + LOGADO);

        assertFalse(loginCom(config, lock, driver).executarLogin());

        assertEquals(Map.of("antigo", "1"), WorkanaClientSupport.carregarCookies(config, new ObjectMapper()));
        verify(driver, never()).getCookies();
        verify(lock).liberar();
        verify(driver).quit();
    }

    @Test
    void sessaoValidaGravaCookies() throws Exception {
        Path arquivo = tempDir.resolve("workana-cookies.json");
        WorkanaConfig config = configComCookies(arquivo);
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);
        when(lock.adquirir(anyString())).thenReturn(true);
        JavaDriverless driver = navegador("https://www.workana.com/messages", "Mensagens", LOGADO);
        when(driver.getCookies()).thenReturn(List.of(Map.of("domain", ".workana.com", "name", "sessid", "value", "abc")));

        assertTrue(loginCom(config, lock, driver).executarLogin());

        assertEquals(Map.of("sessid", "abc"), WorkanaClientSupport.carregarCookies(config, new ObjectMapper()));
    }

    @Test
    void enderecoParecidoNaoValeComoSessaoNemRecebeCredencial() throws Exception {
        Path arquivo = tempDir.resolve("workana-cookies.json");
        for (String url : List.of("https://workana.com.exemplo.org/messages", "https://falsoworkana.com/messages",
                "https://exemplo.org/?x=workana.com", "http://www.workana.com/messages")) {
            Files.writeString(arquivo, "{\"antigo\":\"1\"}");
            assertFalse(WorkanaLoginDriverless.autenticado(url, "Mensagens", LOGADO), url);
            JavaDriverless driver = navegador(url, "Mensagens", LOGADO);
            when(driver.executeScript(org.mockito.ArgumentMatchers.contains("document.querySelectorAll"))).thenReturn(true);
            ChromeSessaoLock lock = mock(ChromeSessaoLock.class);
            when(lock.adquirir(anyString())).thenReturn(true);
            assertFalse(loginCom(configComCookies(arquivo), lock, driver).executarLogin(), url);
            verify(driver, never()).executeScript(org.mockito.ArgumentMatchers.contains("u@example.com"));
            verify(driver, never()).getCookies();
            assertEquals("{\"antigo\":\"1\"}", Files.readString(arquivo));
        }
    }

    @Test
    void cookieDeTerceiroOuSemSessaoPreservaArquivo() throws Exception {
        Path arquivo = tempDir.resolve("workana-cookies.json");
        Files.writeString(arquivo, "{\"antigo\":\"1\"}");
        JavaDriverless driver = navegador("https://www.workana.com/messages", "Mensagens", LOGADO);
        Map<String, Object> externo = Map.of("domain", "outro.org", "name", "sessid", "value", "externo");
        Map<String, Object> cloudflare = Map.of("domain", ".workana.com", "name", "cf_clearance", "value", "x");
        when(driver.getCookies()).thenReturn(List.of(externo, cloudflare));
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);
        when(lock.adquirir(anyString())).thenReturn(true);
        assertFalse(loginCom(configComCookies(arquivo), lock, driver).executarLogin());
        assertEquals("{\"antigo\":\"1\"}", Files.readString(arquivo));

        when(driver.getCookies()).thenReturn(List.of(externo, cloudflare,
            Map.of("domain", ".workana.com", "name", "sessid", "value", "local")));
        assertTrue(loginCom(configComCookies(arquivo), lock, driver).executarLogin());
        assertEquals(Map.of("cf_clearance", "x", "sessid", "local"),
            WorkanaClientSupport.carregarCookies(configComCookies(arquivo), new ObjectMapper()));
    }

    @Test
    void loginPreencheEnviaValidaMessagesPersisteCookiesEEncerra() throws Exception {
        Path arquivo = tempDir.resolve("workana-cookies.json");
        WorkanaConfig config = configComCookies(arquivo);
        config.setEmail("teste@example.com");
        config.setSenha("senha-de-teste");
        ChromeSessaoLock lock = mock(ChromeSessaoLock.class);
        when(lock.adquirir(anyString())).thenReturn(true);
        JavaDriverless driver = mock(JavaDriverless.class);
        AtomicReference<String> url = new AtomicReference<>();
        AtomicBoolean enviado = new AtomicBoolean();
        List<String> navegacoes = new ArrayList<>();
        doAnswer(inv -> {
            String destino = inv.getArgument(0, String.class);
            navegacoes.add(destino);
            url.set(destino);
            return null;
        }).when(driver).get(anyString());
        when(driver.getCurrentUrl()).thenAnswer(inv -> url.get());
        when(driver.getCookies()).thenReturn(List.of(Map.of("domain", "www.workana.com", "name", "sessid", "value", "novo")));
        when(driver.executeScript(anyString())).thenAnswer(inv -> {
            String script = inv.getArgument(0, String.class);
            if ("return document.title".equals(script)) {
                return "Workana";
            }
            if ("return document.documentElement.outerHTML".equals(script)) {
                return url.get().endsWith("/messages")
                    ? LOGADO
                    : "<form><input name=email><input type=password><button>Entrar</button></form>";
            }
            if (script.contains("document.querySelectorAll")
                && (script.contains("input[name=\\'email\\']") || script.contains("input[name=\\'password\\']"))) {
                return true;
            }
            if (script.contains("btn.click()")) {
                enviado.set(true);
            }
            return false;
        });
        WorkanaLoginDriverless login = loginCom(config, lock, driver);

        assertTrue(login.executarLogin());

        assertEquals(List.of("https://www.workana.com/login", "https://www.workana.com/messages"), navegacoes);
        assertTrue(enviado.get());
        assertEquals(Map.of("sessid", "novo"), WorkanaClientSupport.carregarCookies(config, new ObjectMapper()));
        ArgumentCaptor<String> scripts = ArgumentCaptor.forClass(String.class);
        verify(driver, atLeastOnce()).executeScript(scripts.capture());
        String scriptsExecutados = String.join("\n", scripts.getAllValues());
        assertTrue(scriptsExecutados.contains("teste@example.com"));
        assertTrue(scriptsExecutados.contains("senha-de-teste"));
        verify(driver).quit();
        verify(lock).liberar();
        var ordem = inOrder(driver);
        ordem.verify(driver).get("https://www.workana.com/login");
        ordem.verify(driver).get("https://www.workana.com/messages");
    }

    private WorkanaConfig configComCookies(Path arquivo) {
        WorkanaConfig config = new WorkanaConfig();
        config.setEmail("u@example.com");
        config.setSenha("x");
        config.setCookiesArquivo(arquivo.toString());
        return config;
    }

    private JavaDriverless navegador(String url, String titulo, String html) throws Exception {
        JavaDriverless driver = mock(JavaDriverless.class);
        when(driver.getCurrentUrl()).thenReturn(url);
        when(driver.executeScript(anyString())).thenAnswer(inv -> {
            String script = inv.getArgument(0, String.class);
            if ("return document.title".equals(script)) {
                return titulo;
            }
            if ("return document.documentElement.outerHTML".equals(script)) {
                return html;
            }
            return null;
        });
        return driver;
    }

    @SuppressWarnings("unchecked")
    private WorkanaLoginDriverless loginCom(WorkanaConfig config, ChromeSessaoLock lock, JavaDriverless driver) {
        ObjectProvider<TelegramService> telegramProvider = mock(ObjectProvider.class);
        WorkanaLoginDriverless login = new WorkanaLoginDriverless(
            config,
            new ObjectMapper(),
            mock(MfaCodeInbox.class),
            telegramProvider,
            mock(GmailOtpReader.class),
            lock
        ) {
            @Override
            JavaDriverless abrirChrome() {
                return driver;
            }
        };
        // 0 faria o laco de aguardarSemDesafio nao executar e abortar sempre; 1s evita os 60s.
        login.prazoDesafioMillis = 1_000L;
        return login;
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

    @Test
    void perfilDoLoginTemWebglECanvasReaisSemGpuInventada() {
        // brLinux() anuncia GTX 1650 falsa; o Cloudflare da Workana trava nesse desafio.
        var perfil = FreelancerBrBrowser.perfilDoNavegador();
        assertEquals("br-docker-server-xvfb", perfil.name);
        assertEquals("real", perfil.webgl.mode);
        assertEquals("real", perfil.canvas.mode);
        assertEquals("pt-BR", perfil.locale);
    }
}
