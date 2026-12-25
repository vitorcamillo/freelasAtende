package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelancerBrConfig;
import com.freelasatende.config.FreelasConfig;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import io.github.selenium.javaDriverless.JavaDriverless;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import static org.mockito.Mockito.*;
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
    void loginHttpPreservaSessaoSemOrigemOuCookieValido(@TempDir Path dir) throws Exception {
        var gerente = mock(GerenciadorConexoesService.class);
        var auth = new AutenticacaoServiceImpl(new FreelasConfig(), new ObjectMapper(), gerente);
        Path arquivo = dir.resolve("sessao.json");
        var http = mock(HttpClient.class);
        ReflectionTestUtils.setField(auth, "arquivoCookies", arquivo.toString());
        ReflectionTestUtils.setField(auth, "httpClient", http);
        auth.carregarCookiesJson("{\"sgcn\":\"anterior\"}");
        String original = Files.readString(arquivo);
        var resposta = mock(HttpResponse.class);
        doReturn(resposta).when(http).send(any(), any());
        when(resposta.statusCode()).thenReturn(200);
        for (String url : List.of("https://outro.org", "http://99freelas.com.br", "https://www.99freelas.com.br")) {
            when(resposta.uri()).thenReturn(URI.create(url));
            String cookie = url.startsWith("https://www.") ? "tema=claro" : "sgcn=novo";
            when(resposta.headers()).thenReturn(HttpHeaders.of(Map.of("Set-Cookie", List.of(cookie)), (k,v) -> true));
            auth.fazerLogin("teste", "teste");
            assertEquals(original, Files.readString(arquivo));
            assertEquals(Map.of("sgcn", "anterior"), auth.obterCookies());
        }
        String base = "https://www.99freelas.com.br";
        when(resposta.uri()).thenReturn(URI.create(base + "/login"));
        when(resposta.headers()).thenReturn(HttpHeaders.of(Map.of("Set-Cookie", List.of("sgcn=novo", "JSESSIONID=anonimo")), (k,v) -> true));
        when(resposta.body()).thenReturn("<form id='frmEfetuarLogin'></form>" + " ".repeat(1100));
        auth.fazerLogin("teste", "teste");
        assertFalse(auth.verificarSessaoValida());
        assertEquals(Map.of("sgcn", "anterior"), auth.obterCookies());
        assertEquals(original, Files.readString(arquivo));

        when(resposta.statusCode()).thenReturn(302);
        var painel = mock(HttpResponse.class);
        when(painel.statusCode()).thenReturn(200);
        when(painel.uri()).thenReturn(URI.create(base + "/dashboard"));
        when(painel.headers()).thenReturn(HttpHeaders.of(Map.of(), (k,v) -> true));
        when(painel.body()).thenReturn("<form id='frmEfetuarLogin'></form>" + " ".repeat(1100));
        doAnswer(chamada -> {
            java.net.http.HttpRequest req = chamada.getArgument(0);
            if (req.method().equals("POST")) return resposta;
            assertEquals(base + "/dashboard", req.uri().toString());
            assertEquals("sgcn=novo", req.headers().firstValue("Cookie").orElseThrow());
            return painel;
        }).when(http).send(any(), any());
        for (String destino : List.of("https://outro.org", "/mfa/session/confirm/1", "/login", "/dashboard")) {
            when(resposta.headers()).thenReturn(HttpHeaders.of(Map.of("Set-Cookie", List.of("sgcn=novo"),
                "Location", List.of(destino)), (k,v) -> true));
            when(resposta.body()).thenReturn("");
            auth.fazerLogin("teste", "teste");
            assertEquals(original, Files.readString(arquivo));
            assertEquals(Map.of("sgcn", "anterior"), auth.obterCookies());
        }
        verify(painel, times(1)).body();
        verifyNoInteractions(gerente);
        when(painel.body()).thenReturn("<a href='/logout'>Sair</a>" + " ".repeat(1100));
        auth.fazerLogin("teste", "teste");
        assertEquals("novo", new ObjectMapper().readTree(arquivo.toFile()).path("sgcn").asText());
        verify(gerente).marcarSessaoRenovada();
    }

    @Test
    void upworkPreservaArquivoSemSessao(@TempDir Path dir) throws Exception {
        var config = new com.freelasatende.config.UpworkConfig();
        Path arquivo = Files.writeString(dir.resolve("sessao.json"), "anterior");
        config.setCookiesArquivo(arquivo.toString());
        var login = new UpworkLoginDriverless(config, new ObjectMapper(), null, null, null, null);
        var driver = mock(JavaDriverless.class);
        when(driver.getCookies()).thenReturn(List.of(
            Map.of("domain", ".upwork.com", "name", "tema", "value", "claro"),
            Map.of("domain", "outro.org", "name", "master_access_token", "value", "externo")));
        assertEquals(Boolean.FALSE, ReflectionTestUtils.invokeMethod(login, "exportarESalvarCookies", driver));
        assertEquals("anterior", Files.readString(arquivo));
    }

    @Test
    void exportacaoBrExigeOrigemESessaoDaPlataforma(@TempDir Path dir) throws Exception {
        var driver = mock(JavaDriverless.class);
        var config = new FreelancerBrConfig();
        Path arquivo = Files.writeString(dir.resolve("sessao.json"), "anterior");
        config.setCookiesArquivo(arquivo.toString());
        var mapper = new ObjectMapper();
        when(driver.getCurrentUrl()).thenReturn("https://outro.org", "https://www.freelancer.com.br/projetos");
        assertFalse(FreelancerBrSessaoBrowser.exportarCookies(driver, config, mapper));
        var externo = Map.<String, Object>of("domain", "outro.org", "name", "freelancer_live_session", "value", "x");
        when(driver.getCookies()).thenReturn(List.of(externo));
        assertFalse(FreelancerBrSessaoBrowser.exportarCookies(driver, config, mapper));
        assertEquals("anterior", Files.readString(arquivo));
        when(driver.getCookies()).thenReturn(List.of(Map.of("domain", ".freelancer.com.br",
            "name", "freelancer_live_session", "value", "local"), externo));
        assertTrue(FreelancerBrSessaoBrowser.exportarCookies(driver, config, mapper));
        assertEquals("local", mapper.readTree(arquivo.toFile()).path("freelancer_live_session").asText());
        assertThrows(IllegalStateException.class, () -> UpworkLoginDriverless.validarOrigem(driver));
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
