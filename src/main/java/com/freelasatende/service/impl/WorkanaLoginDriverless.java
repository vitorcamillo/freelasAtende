package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.WorkanaConfig;
import com.freelasatende.service.interfaceServico.TelegramService;
import io.github.selenium.javaDriverless.JavaDriverless;
import io.github.selenium.javaDriverless.types.ChromeOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Login automatico da Workana via Chrome real (JavaDriverless), no mesmo padrao de
 * {@link FreelancerLoginDriverless}.
 *
 * <p>A pagina de login fica atras do Cloudflare. Este login NUNCA interage com o desafio
 * nem com captcha: so espera o desafio sumir sozinho por um prazo limitado e, se nao
 * sumir, desiste. Nesse caso o aviso manual de sessao (Telegram) continua valendo.</p>
 *
 * <p>Com sessao validada em {@code /messages}, exporta os cookies para
 * {@code workana.cookies-arquivo} no formato {@code {nome: valor}} lido por
 * {@link WorkanaClientSupport}. Nao envia proposta nem mensagem: apenas autentica.</p>
 *
 * <p>Ativado somente com {@code workana.driverless.enabled=true}.</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "workana.driverless", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
public class WorkanaLoginDriverless {

    private static final long PRAZO_DESAFIO_MILLIS = 60_000L;
    private static final String DOMINIO = "workana.com";
    /** Rotulos de controles de sair. Texto em scripts e conteudo generico nao valida sessao. */
    private static final String[] MARCAS_SESSAO = {
        "/logout", "logout", "log out", "sign out", "cerrar sesión", "encerrar sessão"
    };

    /** Prazo de espera do desafio Cloudflare; ajustavel so em teste. */
    long prazoDesafioMillis = PRAZO_DESAFIO_MILLIS;

    private static final String[] EMAIL_SELECTORS = {
        "input[name='email']",
        "#email",
        "input[type='email']",
        "input[name='username']"
    };
    private static final String[] SENHA_SELECTORS = {
        "input[name='password']",
        "#password",
        "input[type='password']"
    };
    private static final String[] OTP_SELECTORS = {
        "input[name='otp']",
        "input[autocomplete='one-time-code']",
        "input[data-test='otp-input']",
        "input[type='tel']",
        "input[name='token']"
    };
    private static final String[] SUBMIT_TEXTOS = {
        "entrar", "iniciar sessão", "iniciar sesión", "log in", "login",
        "acessar", "continuar", "continue", "sign in"
    };

    private final WorkanaConfig config;
    private final ObjectMapper objectMapper;
    private final MfaCodeInbox mfaCodeInbox;
    private final ObjectProvider<TelegramService> telegramServiceProvider;
    private final GmailOtpReader gmailOtpReader;
    private final ChromeSessaoLock chromeSessaoLock;

    public boolean executarLogin() {
        if (config.getEmail().isBlank() || config.getSenha().isBlank()) {
            log.warn("Credenciais Workana ausentes; defina WORKANA_EMAIL e WORKANA_PASSWORD.");
            return false;
        }
        if (!chromeSessaoLock.adquirir("Workana")) {
            return false;
        }
        JavaDriverless driver = null;
        try {
            log.info("===========================================");
            log.info("   LOGIN WORKANA - JavaDriverless");
            log.info("===========================================");

            driver = abrirChrome();

            driver.get(config.getUrlBase() + "/login");
            if (!aguardarSemDesafio(driver)) {
                return false;
            }

            if (!autenticado(driver.getCurrentUrl(), titulo(driver), html(driver))) {
                if (abortarSeCaptcha(driver)) {
                    return false;
                }
                long inicioLogin = System.currentTimeMillis();
                preencher(driver, EMAIL_SELECTORS, config.getEmail());
                preencher(driver, SENHA_SELECTORS, config.getSenha());
                clicarSubmit(driver);
                TimeUnit.SECONDS.sleep(6);
                if (abortarSeCaptcha(driver)) {
                    return false;
                }

                MarketplaceOtpHandler otp = new MarketplaceOtpHandler(
                    "Workana",
                    "data/workana-otp.txt",
                    OTP_SELECTORS,
                    SUBMIT_TEXTOS,
                    telegramServiceProvider.getIfAvailable(),
                    mfaCodeInbox,
                    150_000L,
                    gmailOtpReader,
                    "from:workana.com (codigo OR código OR code OR verificacion OR verificação OR verification)"
                );
                validarOrigem(driver);
                if (otp.pareceTelaOtp(driver)) {
                    otp.resolver(driver, inicioLogin);
                }
            }

            // Valida numa pagina autenticada: /messages redireciona para /login sem sessao.
            driver.get(config.getUrlBase() + "/messages");
            if (!aguardarSemDesafio(driver)) {
                return false;
            }
            String url = driver.getCurrentUrl();
            if (!autenticado(url, titulo(driver), html(driver))) {
                screenshot(driver, "workana_login_pendente.png");
                log.warn("Login Workana nao concluiu automaticamente. URL: {}", url);
                return false;
            }

            log.info("LOGIN WORKANA BEM-SUCEDIDO.");
            return salvarCookies(exportarCookies(driver));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Login Workana interrompido");
            return false;
        } catch (Exception e) {
            log.error("Erro no login Workana: {}", e.getMessage());
            return false;
        } finally {
            if (driver != null) {
                try { driver.quit(); } catch (Exception ignore) {}
            }
            chromeSessaoLock.liberar();
        }
    }

    /** Abre o Chrome real; package-private para o teste do fluxo usar um navegador simulado. */
    JavaDriverless abrirChrome() throws Exception {
        ChromeOptions options = new ChromeOptions();
        options.addArgument("--start-maximized");
        options.addArgument("--no-sandbox");
        options.addArgument("--disable-dev-shm-usage");
        // Container roda com 1GB total (Java+Chrome+Xvfb).
        options.addArgument("--disable-extensions");
        options.addArgument("--disable-background-networking");
        if (config.isLoginHeadless()) {
            options.addArgument("--headless=new");
            options.addArgument("--window-size=1440,900");
            options.addArgument("--disable-gpu");
        }
        // Perfil honesto (WebGL/canvas reais), o mesmo do Freelancer.com.br: o brLinux()
        // anuncia uma GTX 1650 que nao bate com o renderer real do container e o
        // Cloudflare trata como bot, deixando o desafio preso em "Um momento...".
        options.setFingerprintProfile(FreelancerBrBrowser.perfilDoNavegador());
        try {
            return new JavaDriverless("WorkanaLogin", options, true);
        } catch (Exception e) {
            log.warn("Falha com profile persistente, tentando temporario: {}", e.getMessage());
            return new JavaDriverless("WorkanaLoginTmp-" + System.currentTimeMillis(), options, false);
        }
    }

    /**
     * Espera o desafio do Cloudflare sumir sozinho, sem interagir com ele.
     * Retorna false se o prazo estourar.
     */
    private boolean aguardarSemDesafio(JavaDriverless driver) throws InterruptedException {
        long deadline = System.currentTimeMillis() + prazoDesafioMillis;
        while (System.currentTimeMillis() < deadline) {
            if (!pareceDesafioCloudflare(titulo(driver), html(driver))) {
                return true;
            }
            TimeUnit.SECONDS.sleep(1);
        }
        screenshot(driver, "workana_desafio_cloudflare.png");
        log.warn("Workana exibiu verificacao do Cloudflare que exige humano; login automatico abortado");
        return false;
    }

    private boolean abortarSeCaptcha(JavaDriverless driver) {
        if (!pareceCaptcha(html(driver))) {
            return false;
        }
        screenshot(driver, "workana_captcha.png");
        log.warn("Workana exigiu captcha no login; login automatico abortado");
        return true;
    }

    static boolean pareceDesafioCloudflare(String titulo, String html) {
        String t = minusculo(titulo);
        if (t.contains("just a moment") || t.contains("um momento")
            || t.contains("un momento") || t.contains("attention required")) {
            return true;
        }
        String h = minusculo(html);
        return h.contains("challenges.cloudflare.com")
            // "/cdn-cgi/challenge-platform" NAO serve: o Cloudflare injeta esse script em
            // toda pagina normal (inclusive o form de login). _cf_chl_opt so existe no desafio.
            || h.contains("_cf_chl_opt")
            || h.contains("cf-turnstile");
    }

    static boolean pareceCaptcha(String html) {
        String h = minusculo(html);
        return h.contains("g-recaptcha")
            || h.contains("recaptcha/api")
            || h.contains("data-sitekey")
            || h.contains("hcaptcha.com")
            || h.contains("h-captcha");
    }

    static boolean autenticado(String url, String titulo, String html) {
        if (url == null || url.isBlank()) {
            return false;
        }
        String u = url.toLowerCase(Locale.ROOT);
        if (!SessaoDoNavegador.urlDaPlataforma(url, DOMINIO)) {
            return false;
        }
        if (u.contains("/login") || u.contains("/signup") || u.contains("/register") || u.contains("challenge")) {
            return false;
        }
        if (pareceDesafioCloudflare(titulo, html) || pareceCaptcha(html)) {
            return false;
        }
        // Exige evidencia positiva: pagina vazia, de erro ou com formulario de senha nao e sessao.
        Document document = Jsoup.parse(html == null ? "" : html);
        if (!document.select("input[type=password]").isEmpty()) {
            return false;
        }
        for (Element controle : document.select("a[href], button, input[type=submit], input[type=button]")) {
            String evidencia = minusculo(controle.attr("href") + " " + controle.text() + " " + controle.attr("value"));
            for (String marca : MARCAS_SESSAO) {
                if (evidencia.contains(marca)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Grava os cookies de forma atomica; nunca destroi o arquivo anterior em caso de falha. */
    boolean salvarCookies(Map<String, String> cookies) {
        Map<String, String> validos = new LinkedHashMap<>();
        if (cookies != null) {
            cookies.forEach((nome, valor) -> {
                if (nome != null && !nome.isBlank() && valor != null && !valor.isBlank()) {
                    validos.put(nome, valor);
                }
            });
        }
        if (validos.isEmpty()) {
            log.warn("Nenhum cookie Workana para salvar");
            return false;
        }
        Path destino = Paths.get(config.getCookiesArquivo()).toAbsolutePath();
        Path tmp = null;
        try {
            Path dir = destino.getParent();
            Files.createDirectories(dir);
            tmp = Files.createTempFile(dir, "workana-cookies", ".tmp");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), validos);
            try {
                Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignore) {
                // FS sem POSIX (ex.: Windows): segue sem ajustar permissao.
            }
            try {
                Files.move(tmp, destino, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING);
            }
            log.info("{} cookies Workana salvos em {}", validos.size(), config.getCookiesArquivo());
            return true;
        } catch (Exception e) {
            log.error("Erro ao salvar cookies Workana: {}", e.getMessage());
            if (tmp != null) {
                try { Files.deleteIfExists(tmp); } catch (Exception ignore) {}
            }
            return false;
        }
    }

    private Map<String, String> exportarCookies(JavaDriverless driver) throws Exception {
        Map<String, String> mapa = SessaoDoNavegador.filtrar(driver.getCookies(), DOMINIO);
        // O nome do cookie de sessao da Workana nao e documentado; a pagina logada ja foi conferida e
        // aqui basta recusar um conjunto so com cookies do Cloudflare e de analytics.
        if (mapa.keySet().stream().allMatch(nome -> nome.matches("(?i)(cf_|__cf|_cf|_ga|_gid|_gcl|_fbp).*"))) {
            log.warn("Chrome sem cookie de sessao Workana; arquivo anterior preservado");
            return Map.of();
        }
        log.info("Cookies Workana exportados do Chrome: {}", mapa.size());
        return mapa;
    }

    private static void validarOrigem(JavaDriverless driver) {
        if (!SessaoDoNavegador.urlDaPlataforma(LoginDriverlessDomHelper.urlAtualSegura(driver), DOMINIO)) {
            throw new IllegalStateException("Origem inválida no login Workana");
        }
    }

    private void preencher(JavaDriverless driver, String[] selectors, String valor) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 12_000L;
        while (System.currentTimeMillis() < deadline) {
            for (String sel : selectors) {
                if (LoginDriverlessDomHelper.elementoVisivel(driver, sel)) {
                    injetarValor(driver, sel, valor);
                    return;
                }
            }
            TimeUnit.MILLISECONDS.sleep(300);
        }
        log.warn("Campo Workana nao encontrado para preencher. Tentados: {}", String.join(", ", selectors));
    }

    private void injetarValor(JavaDriverless driver, String selector, String valor) {
        validarOrigem(driver);
        String safe = valor.replace("\\", "\\\\").replace("'", "\\'");
        driver.executeScript(
            "var el = document.querySelector('" + selector.replace("'", "\\'") + "');"
            + "if (el) {"
            + "  el.focus();"
            + "  var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;"
            + "  setter.call(el, '');"
            + "  var text = '" + safe + "';"
            + "  for (var i = 0; i < text.length; i++) {"
            + "    setter.call(el, el.value + text[i]);"
            + "    el.dispatchEvent(new Event('input', {bubbles:true}));"
            + "  }"
            + "  el.dispatchEvent(new Event('change', {bubbles:true}));"
            + "}"
        );
    }

    private void clicarSubmit(JavaDriverless driver) {
        validarOrigem(driver);
        StringBuilder cond = new StringBuilder();
        for (String t : SUBMIT_TEXTOS) {
            if (cond.length() > 0) {
                cond.append(" || ");
            }
            cond.append("t.includes('").append(t).append("')");
        }
        driver.executeScript(
            "function social(b){var t=(b.innerText||b.value||'').toLowerCase();"
            + "  return t.includes('google')||t.includes('facebook')||t.includes('apple')||t.includes('linkedin');}"
            + "var all = Array.from(document.querySelectorAll('button, input[type=submit]'));"
            + "var btn = all.find(function(b){"
            + "  var t=(b.innerText||b.value||'').toLowerCase();"
            + "  return b.offsetParent!==null && !social(b) && (" + cond + ");"
            + "});"
            + "if (!btn) { btn = all.find(function(b){ return b.type==='submit' && b.offsetParent!==null && !social(b); }); }"
            + "if (btn) btn.click();"
        );
    }

    private static String titulo(JavaDriverless driver) {
        try {
            Object t = driver.executeScript("return document.title");
            return t == null ? "" : t.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String html(JavaDriverless driver) {
        try {
            Object h = driver.executeScript("return document.documentElement.outerHTML");
            return h == null ? "" : h.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static void screenshot(JavaDriverless driver, String nome) {
        try { driver.screenshot(nome); } catch (Exception ignore) {}
    }

    private static String minusculo(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
