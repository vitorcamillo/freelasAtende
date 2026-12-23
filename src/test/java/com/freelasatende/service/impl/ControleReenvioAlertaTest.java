package com.freelasatende.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControleReenvioAlertaTest {

    private static final long MINUTO_NANOS = 60_000_000_000L;

    @Test
    @DisplayName("aplica a espera progressiva e desiste na 15a falha")
    void aplicaEsperaProgressivaEDesisteNaDecimaQuintaFalha() {
        long[] relogio = {0L};
        ControleReenvioAlerta controle = new ControleReenvioAlerta(() -> relogio[0]);
        long[] esperasMinutos = {0, 1, 2, 4, 8, 16, 32, 64, 128, 240, 240, 240, 240, 240};

        for (int i = 0; i < esperasMinutos.length; i++) {
            long agora = relogio[0];
            assertFalse(controle.registrarFalha("k"), "falha " + (i + 1));
            long prazo = agora + esperasMinutos[i] * MINUTO_NANOS;
            relogio[0] = prazo - 1;
            assertFalse(controle.podeTentar("k"), "1 ns antes do prazo da falha " + (i + 1));
            relogio[0] = prazo;
            assertTrue(controle.podeTentar("k"), "no prazo da falha " + (i + 1));
        }

        assertTrue(controle.registrarFalha("k"), "15a falha deve desistir");
        assertTrue(controle.podeTentar("k"), "desistencia remove a chave do controle");
    }

    @Test
    @DisplayName("esquecer zera a contagem da chave")
    void esquecerZeraContagem() {
        long[] relogio = {0L};
        ControleReenvioAlerta controle = new ControleReenvioAlerta(() -> relogio[0]);
        controle.registrarFalha("k");
        controle.registrarFalha("k");
        relogio[0] = MINUTO_NANOS;
        controle.registrarFalha("k");

        controle.esquecer("k");
        assertFalse(controle.registrarFalha("k"));
        assertTrue(controle.podeTentar("k"));
    }

    @Test
    @DisplayName("chaves diferentes sao controladas de forma independente")
    void chavesIndependentes() {
        long[] relogio = {0L};
        ControleReenvioAlerta controle = new ControleReenvioAlerta(() -> relogio[0]);
        controle.registrarFalha("a");
        controle.registrarFalha("a");
        controle.registrarFalha("b");

        assertFalse(controle.podeTentar("a"));
        assertTrue(controle.podeTentar("b"));
    }
}
