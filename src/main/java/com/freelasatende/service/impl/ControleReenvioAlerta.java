package com.freelasatende.service.impl;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Controla em memoria o reenvio do alerta de contato liberado.
 *
 * <p>A contagem de falhas zera se o servico reiniciar; a desistencia nao,
 * pois o registro da tentativa permanece no banco.</p>
 */
final class ControleReenvioAlerta {

    static final int MAX_TENTATIVAS = 15;
    private static final long NANOS_POR_MINUTO = 60_000_000_000L;
    private static final long ESPERA_MAXIMA_MINUTOS = 240L;
    private static final long LIMITE_LIMPEZA_NANOS = 24L * 60 * 60 * 1_000_000_000L;

    private final LongSupplier relogioNanos;
    private final Map<String, Falha> falhas = new HashMap<>();

    ControleReenvioAlerta() {
        this(System::nanoTime);
    }

    ControleReenvioAlerta(LongSupplier relogioNanos) {
        this.relogioNanos = relogioNanos;
    }

    synchronized boolean podeTentar(String chave) {
        Falha falha = falhas.get(chave);
        if (falha == null) {
            return true;
        }
        return relogioNanos.getAsLong() - falha.proximaNanos() >= 0;
    }

    synchronized boolean registrarFalha(String chave) {
        long agora = relogioNanos.getAsLong();
        removerExpiradas(agora);
        Falha atual = falhas.get(chave);
        int total = atual == null ? 1 : atual.total() + 1;
        if (total >= MAX_TENTATIVAS) {
            falhas.remove(chave);
            return true;
        }
        long esperaMinutos = esperaMinutos(total);
        falhas.put(chave, new Falha(total, agora + esperaMinutos * NANOS_POR_MINUTO));
        return false;
    }

    synchronized void esquecer(String chave) {
        falhas.remove(chave);
    }

    private void removerExpiradas(long agora) {
        Iterator<Map.Entry<String, Falha>> iterador = falhas.entrySet().iterator();
        while (iterador.hasNext()) {
            Falha falha = iterador.next().getValue();
            if (agora - falha.proximaNanos() > LIMITE_LIMPEZA_NANOS) {
                iterador.remove();
            }
        }
    }

    private static long esperaMinutos(int total) {
        if (total <= 1) {
            return 0L;
        }
        long minutos = 1L << (total - 2);
        return Math.min(ESPERA_MAXIMA_MINUTOS, minutos);
    }

    private record Falha(int total, long proximaNanos) {
    }
}
