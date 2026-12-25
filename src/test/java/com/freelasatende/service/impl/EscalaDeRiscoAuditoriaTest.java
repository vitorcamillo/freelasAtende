package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.dto.QualidadeRascunhoDTO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EscalaDeRiscoAuditoriaTest {
    private final QualidadeRascunhoDTO base = QualidadeRascunhoDTO.builder()
        .scoreNaturalidade(90).scoreClareza(90).scoreConfianca(90).scoreRisco(0)
        .scoreDuplicidade(0).decisaoRecomendada("APROVAR").build();

    private QualidadeRascunhoDTO parse(String json) throws Exception {
        return AvaliadorIaAuditoriaHelper.parseAuditoriaRascunho(new ObjectMapper(), json, base);
    }

    @Test
    void riscoSegueEscalaDosBeneficios() throws Exception {
        var mista = parse("""
            {"naturalidade":9,"clareza":4,"confianca":8,"risco":4}
            """);
        assertEquals(40, mista.getScoreClareza());
        assertEquals(40, mista.getScoreRisco());
        assertEquals(4, parse("{\"clareza\":4,\"naturalidade\":90}").getScoreClareza());
        var longa = parse("""
            {"clareza":90,"naturalidade":88,"risco":5,"duplicidade":4}
            """);
        assertEquals(5, longa.getScoreRisco());
        assertEquals(4, longa.getScoreDuplicidade());
        assertEquals("APROVAR", longa.getDecisaoRecomendada());
        assertEquals(80, parse("{\"clareza\":5,\"naturalidade\":4,\"risco\":4}").getScoreRisco());
        assertEquals(40, parse("{\"clareza\":9,\"naturalidade\":8,\"risco\":4}").getScoreRisco());
    }

    @Test
    void distingueTermoTecnicoDeRevelacao() throws Exception {
        var tecnica = parse("""
            {"decisao":"BLOQUEAR","comentario":"teste do sistema com bot e botao de validacao"}
            """);
        assertEquals("REESCREVER", AvaliadorIaAuditoriaHelper.combinarAuditoria(base, tecnica).getDecisaoRecomendada());
        var risco = parse("""
            {"decisao":"BLOQUEAR","comentario":"revela uso de IA"}
            """);
        assertEquals("BLOQUEAR", AvaliadorIaAuditoriaHelper.combinarAuditoria(base, risco).getDecisaoRecomendada());
    }
}
