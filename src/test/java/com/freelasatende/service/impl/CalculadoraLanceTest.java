package com.freelasatende.service.impl;

import com.freelasatende.model.enums.TipoServico;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CalculadoraLanceTest {

    @ParameterizedTest
    @CsvSource({
        "AUTOMACAO,500,,,600.00,media menos 10% (elevado ao piso)",
        "APLICATIVO,,2500,,3000.00,tabela (elevado ao piso)",
        "SISTEMA,1509.97,,,2000.00,media menos 10% (elevado ao piso)",
        "SITE,1509.97,1800,,1358.97,media menos 10%",
        "SITE,1000.05,,,900.05,media menos 10%",
        "SITE,,1200,,1200.00,tabela",
        "SITE,0,0,,900.00,tabela",
        "SITE,-1,-100,,900.00,tabela",
        "SISTEMA,,,,3500.00,tabela",
        "SITE,,300,400,500.00,tabela (elevado ao piso)",
        "SITE,100,,700,700.00,media menos 10% (elevado ao minimo do site)",
        "SITE,,,950.001,950.01,tabela (elevado ao minimo do site)",
        "SITE,,500,500,500.00,tabela"
    })
    void calculaValorEOrigem(TipoServico tipo, BigDecimal media, BigDecimal tabela,
                             BigDecimal minimo, BigDecimal esperado, String origem) {
        var lance = CalculadoraLance.calcular(tipo, media, null, tabela, minimo);

        assertEquals(esperado, lance.valor());
        assertEquals(origem, lance.origem());
        assertEquals(media, lance.media());
    }

    @ParameterizedTest
    @CsvSource({",30", "-1,30", "0,30", "1,1", "15,15", "9999,9999", "10000,9999"})
    void limitaPrazoOuUsaPadrao(Integer duracao, int esperado) {
        var lance = CalculadoraLance.calcular(TipoServico.SISTEMA, null, duracao, null, null);

        assertEquals(esperado, lance.prazoDias());
    }
}
