package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.WorkanaConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WorkanaValorSemMilharTest {
    @Test
    void leFaixaComESemMilhar() throws Exception {
        var root = new ObjectMapper().readTree("""
            {"results":{"results":[{"slug":"teste","budget":"1500 a 2.500,50"}]}}
            """);
        var projeto = new WorkanaProjectParser(new WorkanaConfig()).parseProjetos(root).get(0);
        assertEquals("1500", projeto.getValorMinimo().toPlainString());
        assertEquals("2500.50", projeto.getOrcamento().toPlainString());
    }
}
