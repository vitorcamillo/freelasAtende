package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelasConfig;
import com.freelasatende.service.interfaceServico.AutenticacaoService;
import com.freelasatende.util.FreelasApiUtils;

import javax.net.ssl.SSLSession;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import com.freelasatende.model.enums.PlataformaFreela;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;

class ScraperHttpClient {

    private static final Duration TIMEOUT_CHROME = Duration.ofSeconds(45);

    private final AutenticacaoService autenticacaoService;
    private final FreelasConfig freelasConfig;
    private final ObjectMapper objectMapper;
    private final String arquivoCookies;
    private final String httpScript;
    private HttpClient httpClient;

    ScraperHttpClient(
        AutenticacaoService autenticacaoService,
        FreelasConfig freelasConfig,
        ObjectMapper objectMapper,
        String arquivoCookies,
        String httpScript
    ) {
        this.autenticacaoService = autenticacaoService;
        this.freelasConfig = freelasConfig;
        this.objectMapper = objectMapper;
        this.arquivoCookies = arquivoCookies;
        this.httpScript = httpScript;
    }

    String get(String url, String referer) throws Exception {
        Map<String, String> cookies = autenticacaoService.obterCookies();

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("User-Agent", freelasConfig.getUserAgent())
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
            .header("Referer", referer)
            .header("Upgrade-Insecure-Requests", "1")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "same-origin")
            .header("Sec-Fetch-User", "?1")
            .header("sec-ch-ua", "\"Microsoft Edge\";v=\"147\", \"Not.A/Brand\";v=\"8\", \"Chromium\";v=\"147\"")
            .header("sec-ch-ua-mobile", "?0")
            .header("sec-ch-ua-platform", "\"Linux\"")
            .header("Cookie", construirCookieHeader(cookies))
            .timeout(Duration.ofSeconds(30))
            .GET()
            .build();

        HttpResponse<String> response = enviar(request);
        if (response.statusCode() >= 400) {
            ChromeResponse chrome = requestViaChrome(
                "GET",
                url,
                null,
                referer,
                "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                null
            );
            if (chrome.statusCode() >= 400 || chrome.statusCode() <= 0) {
                throw new IllegalStateException("GET " + URI.create(url).getPath()
                    + " retornou HTTP " + chrome.statusCode());
            }
            return chrome.body();
        }

        return response.body();
    }

    HttpResponse<String> postJson(String url, String body, String referer) throws Exception {
        Map<String, String> cookies = autenticacaoService.obterCookies();

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("User-Agent", freelasConfig.getUserAgent())
            .header("Accept", "text/plain,*/*;q=0.01")
            .header("Accept-Language", "pt-BR")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Content-Type", "application/json")
            .header("Referer", referer)
            .header("Cookie", construirCookieHeader(cookies))
            .timeout(Duration.ofSeconds(30))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();

        HttpResponse<String> response = enviar(request);
        if (response.statusCode() >= 400
            && isCloudflareChallenge(response.statusCode(), response.headers(), response.body())) {
            ChromeResponse chrome = requestViaChrome(
                "POST",
                url,
                body,
                referer,
                "text/plain,*/*;q=0.01",
                "application/json"
            );
            return new SimpleStringHttpResponse(chrome);
        }
        return response;
    }

    HttpResponse<String> postForm(String url, String body, String referer) throws Exception {
        Map<String, String> cookies = autenticacaoService.obterCookies();

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("User-Agent", freelasConfig.getUserAgent())
            .header("Accept", "text/plain,*/*;q=0.01")
            .header("Accept-Language", "pt-BR")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Referer", referer)
            .header("Cookie", construirCookieHeader(cookies))
            .timeout(Duration.ofSeconds(30))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();

        HttpResponse<String> response = enviar(request);
        if (response.statusCode() >= 400
            && isCloudflareChallenge(response.statusCode(), response.headers(), response.body())) {
            ChromeResponse chrome = requestViaChrome(
                "POST",
                url,
                body,
                referer,
                "text/plain,*/*;q=0.01",
                "application/x-www-form-urlencoded; charset=UTF-8"
            );
            return new SimpleStringHttpResponse(chrome);
        }
        return response;
    }

    HttpResponse<String> postSemBody(String url, String referer) throws Exception {
        Map<String, String> cookies = autenticacaoService.obterCookies();

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("User-Agent", freelasConfig.getUserAgent())
            .header("Accept", "text/plain,*/*;q=0.01")
            .header("Accept-Language", "pt-BR")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer)
            .header("Cookie", construirCookieHeader(cookies))
            .timeout(Duration.ofSeconds(30))
            .POST(HttpRequest.BodyPublishers.noBody())
            .build();

        HttpResponse<String> response = enviar(request);
        if (response.statusCode() >= 400
            && isCloudflareChallenge(response.statusCode(), response.headers(), response.body())) {
            ChromeResponse chrome = requestViaChrome(
                "POST",
                url,
                "",
                referer,
                "text/plain,*/*;q=0.01",
                ""
            );
            return new SimpleStringHttpResponse(chrome);
        }
        return response;
    }

    JsonNode getServico(String url, String path, String referer) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .header("User-Agent", freelasConfig.getUserAgent())
            .header("Accept", "text/plain,*/*;q=0.01")
            .header("Accept-Language", "pt-BR")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", referer)
            .header("Cookie", construirCookieHeader(autenticacaoService.obterCookies()))
            .timeout(Duration.ofSeconds(30))
            .GET()
            .build();

        HttpResponse<String> response = enviar(request);
        String body = response.body();
        if (response.statusCode() >= 400) {
            ChromeResponse chrome = requestViaChrome(
                "GET",
                url,
                null,
                referer,
                "text/plain,*/*;q=0.01",
                null
            );
            if (chrome.statusCode() >= 400 || chrome.statusCode() <= 0) {
                throw new IllegalStateException("GET " + path + " retornou HTTP " + chrome.statusCode());
            }
            body = chrome.body();
        }
        return FreelasApiUtils.decodeUrlEncodedJson(objectMapper, body);
    }

    private synchronized HttpClient getHttpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        }
        return httpClient;
    }

    private String construirCookieHeader(Map<String, String> cookies) {
        StringBuilder sb = new StringBuilder();
        if (cookies != null) {
            for (Map.Entry<String, String> entry : cookies.entrySet()) {
                if (sb.length() > 0) {
                    sb.append("; ");
                }
                sb.append(entry.getKey()).append("=").append(entry.getValue());
            }
        }
        return sb.toString();
    }

    private ChromeResponse requestViaChrome(
        String method,
        String url,
        String body,
        String referer,
        String accept,
        String contentType
    ) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(httpScript);
        command.add("--method");
        command.add(method);
        command.add("--url");
        command.add(url);
        command.add("--cookie-file");
        command.add(arquivoCookies);
        command.add("--accept");
        command.add(accept != null ? accept : "*/*");
        if (referer != null && !referer.isBlank()) {
            command.add("--referer");
            command.add(referer);
        }
        if (contentType != null && !contentType.isBlank()) {
            command.add("--content-type");
            command.add(contentType);
        }

        boolean post = "POST".equals(method);
        try {
            String output = PythonHttpProcess.run(command, body, TIMEOUT_CHROME);
            JsonNode root = objectMapper.readTree(output);
            int status = root.path("status").asInt();
            if (status <= 0 || root.hasNonNull("error")) {
                throw FalhaDePost.processo(FREELAS_99, post, root.path("antes_do_envio").isBoolean()
                    && root.path("antes_do_envio").booleanValue());
            }
            String decoded = new String(Base64.getDecoder().decode(root.required("body_base64").textValue()),
                StandardCharsets.UTF_8);
            return new ChromeResponse(status, decoded, URI.create(root.path("url").asText(url)),
                root.path("location").asText(""));
        } catch (MarketplaceAdapterException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            boolean naoIniciou = e instanceof java.io.IOException && e.getMessage() != null
                && e.getMessage().startsWith("Cannot run program ");
            throw FalhaDePost.processo(FREELAS_99, post, naoIniciou);
        }
    }

    private HttpResponse<String> enviar(HttpRequest request) {
        boolean post = "POST".equals(request.method());
        try {
            HttpClient client = post ? RespostaEnvio.semRedirecionamento(getHttpClient()) : getHttpClient();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw FalhaDePost.transporte(FREELAS_99, post, e);
        }
    }

    /**
     * Verdadeiro somente quando a resposta e um desafio do Cloudflare — ou seja,
     * a requisicao NAO chegou a origem e um reenvio nao duplica o efeito no
     * servidor. Status 403/503 com header {@code cf-mitigated: challenge} ou
     * corpo tipico de challenge ({@code challenge-platform}, {@code cf-chl},
     * {@code Just a moment}).
     */
    static boolean isCloudflareChallenge(int status, HttpHeaders headers, String body) {
        if (status != 403 && status != 503) {
            return false;
        }
        if (headers != null) {
            String mitigated = String.join(",", headers.allValues("cf-mitigated"));
            if (mitigated.toLowerCase(Locale.ROOT).contains("challenge")) {
                return true;
            }
        }
        if (body == null) {
            return false;
        }
        return body.contains("challenge-platform")
            || body.contains("cf-chl")
            || body.contains("Just a moment");
    }

    private record ChromeResponse(int statusCode, String body, URI uri, String location) {
    }

    private static final class SimpleStringHttpResponse implements HttpResponse<String> {
        private final int statusCode;
        private final String body;
        private final URI uri;

        private final String location;

        private SimpleStringHttpResponse(ChromeResponse chrome) {
            this.statusCode = chrome.statusCode();
            this.body = chrome.body();
            this.uri = chrome.uri();
            this.location = chrome.location();
        }

        @Override
        public int statusCode() {
            return statusCode;
        }

        @Override
        public HttpRequest request() {
            return null;
        }

        @Override
        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public HttpHeaders headers() {
            return HttpHeaders.of(location.isBlank() ? Map.of() : Map.of("Location", List.of(location)), (name, value) -> true);
        }

        @Override
        public String body() {
            return body;
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return uri;
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_2;
        }
    }
}

final class RespostaEnvio {
    private static final HttpClient SEM_REDIRECT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30)).followRedirects(HttpClient.Redirect.NEVER).build();

    private RespostaEnvio() {}

    static HttpClient semRedirecionamento(HttpClient client) {
        return client.followRedirects() == HttpClient.Redirect.NORMAL ? SEM_REDIRECT : client;
    }

    static void verificarPostApi(PlataformaFreela plataforma, HttpResponse<String> resposta) {
        // O cliente classifica os 4xx, inclusive o 403 de destinatário inacessível do Freelancer.
        int status = resposta.statusCode();
        if (status >= 400 && status < 500) return;
        verificar(plataforma, resposta, true);
        // A API não confirma o envio com redirecionamento nem com página HTML.
        if (status == 302 || status == 303 || (resposta.body() != null && resposta.body().stripLeading().startsWith("<"))) {
            throw FalhaDePost.incerto(plataforma);
        }
    }

    static void verificar(PlataformaFreela plataforma, HttpResponse<String> resposta, boolean post) {
        if (resposta == null) throw FalhaDePost.processo(plataforma, post, false);
        int status = resposta.statusCode();
        String destino = resposta.headers() == null ? "" : resposta.headers().firstValue("Location").orElse("");
        String corpo = resposta.body();
        if (status == 401 || login(destino) || login(String.valueOf(resposta.uri())) || paginaLogin(corpo, post)
            || (status == 403 && (plataforma != PlataformaFreela.WORKANA
                || WorkanaErrorClassifier.tipoErroEnvio(resposta) == MarketplaceAdapterErrorType.FALHA_AUTENTICACAO))) {
            throw new MarketplaceAdapterException(plataforma, MarketplaceAdapterErrorType.FALHA_AUTENTICACAO,
                "Sessao expirada em " + plataforma);
        }
        if (post && status != 302 && status != 303) FalhaDePost.verificarStatus(plataforma, status);
        if (!post && status >= 500) throw FalhaDePost.processo(plataforma, false, true);
    }

    private static boolean login(String url) {
        return url.split("[?#]", 2)[0].matches("(?i)(?:.*/)?(?:login|sign-in|signin|entrar|desafio|challenge|challenge-platform)(?:[/.].*)?");
    }

    /**
     * Pagina lida antes do envio so conta pelo titulo: a Cloudflare injeta "challenge-platform" em
     * paginas normais, e uma pagina logada pode trazer um formulario de senha escondido.
     */
    private static boolean paginaLogin(String corpo, boolean post) {
        if (corpo == null || !corpo.contains("<")) return false;
        var doc = org.jsoup.Jsoup.parse(corpo);
        if (doc.title().matches("(?i)(login|entrar|sign in|just a moment)(\\b.*)")) return true;
        return post && (doc.selectFirst("input[type=password], form#login, form#login-form") != null
            || doc.select("form[action]").stream().anyMatch(form -> login(form.attr("action"))));
    }
}
