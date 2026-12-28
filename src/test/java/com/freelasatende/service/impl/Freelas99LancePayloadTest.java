package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class Freelas99LancePayloadTest {

    private final Projeto projeto = new Projeto();
    private final Proposta proposta = new Proposta();

    @Test
    void montaCamposExatosParaMelhorarProposta() {
        projeto.setId(42L);
        proposta.setValorProposto(new BigDecimal("1080.005"));
        proposta.setValorMinimo(new BigDecimal("950.12"));
        proposta.setMensagem("Posso entregar em sete dias.");
        assertEquals(Map.ofEntries(
            entry("idProjeto", "42"),
            entry("isAdmin", false),
            entry("oferta", "1080.01"),
            entry("oferta_htmlid", "oferta"),
            entry("duracaoEstimada", 7),
            entry("duracaoEstimada_htmlid", "duracao-estimada"),
            entry("proposta", "Posso entregar em sete dias."),
            entry("proposta_htmlid", "proposta"),
            entry("promover", false),
            entry("promover_htmlid", "highlight-bid"),
            entry("novaProposta", false),
            entry("valorMinimoCents", 95012),
            entry("confirmarAcao", false)
        ), Freelas99LancePayload.montar(projeto, proposta, 7, false));
    }

    @Test
    void montaNovaPropostaSemMensagemNemMinimo() {
        proposta.setValorProposto(BigDecimal.TEN);
        Map<String, Object> dados = Freelas99LancePayload.montar(projeto, proposta, 1, true);
        assertEquals(true, dados.get("novaProposta"));
        assertEquals("10.00", dados.get("oferta"));
        assertEquals("", dados.get("proposta"));
        assertEquals(0, dados.get("valorMinimoCents"));
        assertFalse(dados.containsKey("confirmarPadraoDetectado"));
    }

    @Test
    void rejeitaValorAusenteZeroOuNegativo() {
        for (BigDecimal valor : new BigDecimal[]{null, BigDecimal.ZERO, BigDecimal.ONE.negate()}) {
            proposta.setValorProposto(valor);
            assertThrows(IllegalArgumentException.class,
                () -> Freelas99LancePayload.montar(projeto, proposta, 1, true));
        }
    }

    @Test
    void rejeitaPrazoInferiorAUmDia() {
        proposta.setValorProposto(BigDecimal.TEN);
        assertThrows(IllegalArgumentException.class,
            () -> Freelas99LancePayload.montar(projeto, proposta, 0, false));
    }
}
