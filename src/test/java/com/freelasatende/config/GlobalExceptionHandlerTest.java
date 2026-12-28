package com.freelasatende.config;

import com.freelasatende.exception.TransicaoInvalidaException;
import com.freelasatende.model.dto.ErrorResponse;
import com.freelasatende.service.impl.SystemHealthTracker;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GlobalExceptionHandlerTest {

    @Test
    void painelInformaSchemaAusenteNoH2SemExporSql() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:;MODE=PostgreSQL"));
        var handler = new GlobalExceptionHandler(new SystemHealthTracker());
        var request = new MockHttpServletRequest("GET", "/api/dashboard/resumo");
        var erro = assertThrows(DataAccessException.class,
            () -> jdbc.queryForList("select * from configuracoes"));

        var resposta = handler.handleGeneric(erro, request);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, resposta.getStatusCode());
        assertEquals("SCHEMA_AUSENTE", resposta.getBody().getCode());
        assertEquals("Painel em modo degradado. Faltam tabelas no banco de dados.", resposta.getBody().getMessage());
    }

    @Test
    void rotaInexistenteNaoContaComoErroOperacional() {
        SystemHealthTracker healthTracker = new SystemHealthTracker();
        GlobalExceptionHandler handler = new GlobalExceptionHandler(healthTracker);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/dashboard/status");

        ResponseEntity<ErrorResponse> response = handler.handleNotFound(
            new NoResourceFoundException(HttpMethod.GET, "api/dashboard/status"),
            request
        );

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("NOT_FOUND", response.getBody().getCode());
        assertNull(response.getBody().getErrorId());
        assertEquals(0, healthTracker.getTotalErrosHoje());
    }

    @Test
    void requisicaoQueARotaNaoAceitaDevolveErroDoClienteSemContarFalha() {
        SystemHealthTracker healthTracker = new SystemHealthTracker();
        GlobalExceptionHandler handler = new GlobalExceptionHandler(healthTracker);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/auth/login");

        ResponseEntity<ErrorResponse> metodo = handler.handleRequisicaoNaoSuportada(
            new HttpRequestMethodNotSupportedException("GET", List.of("POST")), request);
        ResponseEntity<ErrorResponse> tipo = handler.handleRequisicaoNaoSuportada(
            new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)), request);
        ResponseEntity<ErrorResponse> parametro = handler.handleRequisicaoNaoSuportada(
            new MissingServletRequestParameterException("modo", "ModoSistema"), request);

        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, metodo.getStatusCode());
        assertEquals(Set.of(HttpMethod.POST), metodo.getHeaders().getAllow());
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, tipo.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, parametro.getStatusCode());
        assertEquals("REQUISICAO_NAO_SUPORTADA", parametro.getBody().getCode());
        assertNull(parametro.getBody().getErrorId());
        assertEquals(0, healthTracker.getTotalErrosHoje());
    }

    @Test
    void transicaoInvalidaEConflitoEIllegalStateGenericoSegueErroInterno() {
        SystemHealthTracker healthTracker = new SystemHealthTracker();
        GlobalExceptionHandler handler = new GlobalExceptionHandler(healthTracker);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ml-lab/runs/1/pausar");

        ResponseEntity<ErrorResponse> transicao = handler.handleTransicaoInvalida(
            new TransicaoInvalidaException("Run ja esta parado."), request);
        ResponseEntity<ErrorResponse> interno = handler.handleIllegalState(
            new IllegalStateException("IA indisponivel"), request);

        assertEquals(HttpStatus.CONFLICT, transicao.getStatusCode());
        assertEquals("TRANSICAO_INVALIDA", transicao.getBody().getCode());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, interno.getStatusCode());
        assertEquals(1, healthTracker.getTotalErrosHoje());
    }
}
