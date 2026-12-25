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
        verifyNoInteractions(gerente);
        when(resposta.headers()).thenReturn(HttpHeaders.of(Map.of("Set-Cookie", List.of("sgcn=novo")), (k,v) -> true));
        auth.fazerLogin("teste", "teste");
        verify(gerente).marcarSessaoRenovada();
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
