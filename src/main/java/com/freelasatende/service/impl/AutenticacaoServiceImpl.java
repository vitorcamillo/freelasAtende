package com.freelasatende.service.impl;

import com.freelasatende.config.FreelasConfig;
import com.freelasatende.service.interfaceServico.AutenticacaoService;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.util.RedatorSegredos;
import com.freelasatende.util.RetryUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Implementação do serviço de autenticação no 99Freelas.
 * Gerencia cookies de sessão e re-login automático.
 * Suporta cookies vindos do JavaDriverless (CAPTCHA solver).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutenticacaoServiceImpl implements AutenticacaoService {

    private final FreelasConfig freelasConfig;
    private final ObjectMapper objectMapper;
    private final GerenciadorConexoesService gerenciadorConexoes;

    @Value("${auth.cookies-arquivo:data/cookies.json}")
    private String arquivoCookies;

    /** Cookies de sessão ativos (thread-safe) */
    private final AtomicReference<Map<String, String>> cookiesAtual =
        new AtomicReference<>(new HashMap<>());
    private final AtomicLong versaoCookies = new AtomicLong(0);

    private HttpClient httpClient;

    private synchronized HttpClient getHttpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        }
        return httpClient;
    }

    @PostConstruct
    public void init() {
        if (!carregarCookies()) {
            log.info("Cookies não encontrados, será necessário fazer login");
        } else {
            log.info("Cookies carregados: {} cookies", cookiesAtual.get().size());
        }
    }

    @Override
    public boolean verificarSessaoValida() {
        if (cookiesAtual.get().isEmpty()) {
            return false;
        }

        try {
            Map<String, String> atuais = cookiesAtual.get();
            Map<String, String> candidatos = new HashMap<>(atuais);
            boolean valida = confirmarDashboard(candidatos);
            if (valida && !atuais.equals(candidatos)) atualizarCookiesAtuais(candidatos);
            log.debug("Sessão válida: {}", valida);
            return valida;

        } catch (Exception e) {
            log.warn("Erro ao verificar sessão: {}", RedatorSegredos.mensagemSegura(e));
            return false;
        }
    }

    @Override
    public void renovarSessaoSeNecessario() {
        if (!verificarSessaoValida()) {
            log.info("Sessão inválida, tentando re-login");
            fazerLogin(freelasConfig.getEmail(), freelasConfig.getSenha());
        }
    }

    @Override
    public void fazerLogin(String email, String senha) {
        try {
            log.info("Tentando login com email: ***");

            String dadosForm = "email=" + URLEncoder.encode(email, java.nio.charset.StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(senha, java.nio.charset.StandardCharsets.UTF_8);

            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(urlBase() + "/login"))
                .header("User-Agent", freelasConfig.getUserAgent())
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Referer", urlBase() + "/")
                .header("Origin", urlBase())
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(dadosForm))
                .build();

            HttpResponse<String> response = getHttpClient().send(
                request,
                HttpResponse.BodyHandlers.ofString()
            );

            Map<String, String> candidatos = obterCookies();
            candidatos.keySet().removeAll(java.util.Set.of("sgcn", "JSESSIONID", "_freelas_session"));
            Map<String, String> novos = respostaLoginValida(response) ? extrairTodosCookies(response) : Map.of();
            if (!novos.isEmpty()) {
                candidatos.putAll(novos);
                if (!confirmarDashboard(candidatos)) return;
                synchronized (this) {
                    persistirCookies(candidatos);
                    atualizarCookiesAtuais(candidatos);
                }
                gerenciadorConexoes.marcarSessaoRenovada();
                log.info("Login realizado com sucesso — {} cookies ativos",
                    candidatos.size());
            } else {
                log.error("Login falhou - resposta sem sessão válida. " +
                    "Cloudflare pode estar bloqueando. Use JavaDriverless para login inicial.");
            }

        } catch (Exception e) {
            log.error("Erro ao fazer login: {}", RedatorSegredos.mensagemSegura(e));
        }
    }

    /**
     * Carrega cookies exportados pelo JavaDriverless.
     * Chamado quando o CAPTCHA solver exporta cookies para data/cookies.json
     */
    @Override
    public synchronized void carregarCookiesJson(String jsonCookies) {
        Map<String, String> cookies = new HashMap<>();
        try {
            var raiz = objectMapper.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readTree(jsonCookies);
            if (raiz != null && raiz.isObject()) {
                raiz.fields().forEachRemaining(campo -> {
                    var valor = campo.getValue();
                    if (campo.getKey().isBlank() || !valor.isTextual()) {
                        throw new IllegalArgumentException("Cookie invalido");
                    }
                    if (!valor.asText().isBlank()) cookies.put(campo.getKey(), valor.asText());
                });
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalArgumentException("JSON de cookies invalido. Use nomes e valores em texto.");
        }
        if (cookies.isEmpty()) throw new IllegalArgumentException("Informe ao menos um cookie com valor.");
        try {
            persistirCookies(cookies);
            atualizarCookiesAtuais(cookies);
        } catch (IOException e) {
            throw new IllegalStateException("Nao foi possivel salvar os cookies.", e);
        }
    }

    @Override
    public synchronized void salvarCookies() {
        try {
            persistirCookies(cookiesAtual.get());
        } catch (IOException e) {
            log.error("Erro ao salvar cookies: {}", RedatorSegredos.mensagemSegura(e));
        }
    }

    private void persistirCookies(Map<String, String> cookies) throws IOException {
        Path arquivo = Paths.get(arquivoCookies).toAbsolutePath();
        if (Files.exists(arquivo) && Files.size(arquivo) > 0) {
            Path backup = arquivo.resolveSibling(arquivo.getFileName() + ".bak-" + System.currentTimeMillis());
            SessaoDoNavegador.gravarAtomico(backup, Files.readString(arquivo));
        }
        SessaoDoNavegador.gravarAtomico(arquivo, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(cookies));
    }

    @Override
    public boolean carregarCookies() {
        try {
            Path arquivo = Paths.get(arquivoCookies);
            if (Files.exists(arquivo)) {
                @SuppressWarnings("unchecked")
                Map<String, String> cookies = objectMapper.readValue(
                    arquivo.toFile(),
                    objectMapper.getTypeFactory().constructMapType(HashMap.class, String.class, String.class)
                );

                if (!cookies.isEmpty()) {
                    atualizarCookiesAtuais(cookies);
                    log.info("Cookies carregados com sucesso: {} cookies", cookies.size());
                    return true;
                }
            }
        } catch (Exception e) {
            log.warn("Erro ao carregar cookies do arquivo.");
        }
        return false;
    }

    @Override
    public Map<String, String> obterCookies() {
        return new HashMap<>(cookiesAtual.get());
    }

    @Override
    public long versaoCookies() {
        return versaoCookies.get();
    }

    private boolean respostaLoginValida(HttpResponse<String> response) {
        URI destino = response.uri();
        if (destino == null || !SessaoDoNavegador.urlDaPlataforma(destino.toString(), "99freelas.com.br")
                || paginaLogin(response.body())) return false;
        if (response.statusCode() == 302 || response.statusCode() == 303) {
            String location = response.headers().firstValue("Location").orElse("");
            if (location.isBlank()) return false;
            destino = destino.resolve(location).normalize();
        } else if (response.statusCode() / 100 != 2) {
            return false;
        }
        return SessaoDoNavegador.urlDaPlataforma(destino.toString(), "99freelas.com.br")
            && !destino.getPath().matches("(?i).*/(login|mfa)([/.;].*)?");
    }

    private boolean paginaLogin(String html) {
        return html != null && (html.contains("frmEfetuarLogin") || html.contains("Faça seu login")
            || html.contains("Entrar na conta"));
    }

    private boolean confirmarDashboard(Map<String, String> cookies) throws Exception {
        URI painel = URI.create(urlBase() + "/dashboard");
        if (!SessaoDoNavegador.urlDaPlataforma(painel.toString(), "99freelas.com.br")) return false;
        HttpRequest request = HttpRequest.newBuilder()
            .uri(painel)
            .header("User-Agent", freelasConfig.getUserAgent())
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
            .header("Cookie", construirCookieHeader(cookies))
            .timeout(Duration.ofSeconds(30))
            .GET()
            .build();

        HttpResponse<String> response = getHttpClient().send(
            request,
            HttpResponse.BodyHandlers.ofString()
        );
        String html = response.body();
        if (response.statusCode() != 200 || !painel.equals(response.uri())
                || html == null || html.length() <= 1000 || paginaLogin(html)) return false;
        cookies.putAll(extrairTodosCookies(response));
        return true;
    }

    private void atualizarCookiesAtuais(Map<String, String> cookies) {
        cookiesAtual.set(new HashMap<>(cookies));
        versaoCookies.incrementAndGet();
    }

    private String construirCookieHeader(Map<String, String> cookies) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(entry.getKey()).append("=").append(entry.getValue());
        }
        return sb.toString();
    }

    private String urlBase() {
        return freelasConfig.getUrlBase();
    }

    private Map<String, String> extrairTodosCookies(HttpResponse<?> response) {
        Map<String, String> cookies = new HashMap<>();

        String host = response.uri().getHost();
        for (String header : response.headers().allValues("set-cookie")) {
            for (HttpCookie cookie : HttpCookie.parse(header)) {
                String dominio = cookie.getDomain();
                if (dominio != null) {
                    if (dominio.startsWith(".")) dominio = dominio.substring(1);
                    if (!SessaoDoNavegador.pertence(dominio, "99freelas.com.br")
                            || !SessaoDoNavegador.pertence(host, dominio)) continue;
                }
                if (!cookie.hasExpired() && !cookie.getValue().isBlank()) {
                    cookies.put(cookie.getName(), cookie.getValue());
                }
            }
        }
        return cookies.containsKey("sgcn") || cookies.containsKey("JSESSIONID")
            || cookies.containsKey("_freelas_session") ? cookies : Map.of();
    }
}
