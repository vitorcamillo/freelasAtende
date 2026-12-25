package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class EscopoPorPalavraInteiraTest {
    private boolean capaz(String titulo, String resposta) {
        Projeto projeto = new Projeto();
        projeto.setTitulo(titulo);
        return AvaliadorIaAvaliacaoHelper.interpretarRespostaAvaliacao(projeto, resposta).capaz();
    }

    @ParameterizedTest
    @ValueSource(strings = {"we need to make a REST API in Java", "deliver swiftly",
        "catálogo de produtos em Spring", "agenda para psicólogo"})
    void aceita(String titulo) {
        assertTrue(capaz(titulo, "SIM"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Make.com", "Swift", "Criar logo"})
    void bloqueia(String titulo) {
        assertFalse(capaz(titulo, "SIM"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Criar composite", "Implementar requisito onsite"})
    void naoInfereSite(String titulo) {
        assertFalse(capaz(titulo, "NAO - exige certificado"));
    }
}
