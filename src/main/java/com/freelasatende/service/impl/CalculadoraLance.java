package com.freelasatende.service.impl;

import com.freelasatende.model.enums.TipoServico;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class CalculadoraLance {

    private static final BigDecimal FATOR_MEDIA = new BigDecimal("0.90");

    private CalculadoraLance() {
    }

    record Lance(BigDecimal valor, int prazoDias, BigDecimal media, String origem) {}

    static Lance calcular(TipoServico tipo, BigDecimal media, Integer duracaoMediaDias,
                          BigDecimal precoTabela, BigDecimal minimoSite) {
        BigDecimal valor;
        String origem;
        if (media != null && media.signum() > 0) {
            valor = media.multiply(FATOR_MEDIA);
            origem = "media menos 10%";
        } else {
            valor = precoTabela != null && precoTabela.signum() > 0 ? precoTabela : tipo.precoInicial();
            origem = "tabela";
        }

        boolean prevaleceSite = minimoSite != null && minimoSite.compareTo(tipo.piso()) > 0;
        BigDecimal limite = prevaleceSite ? minimoSite.setScale(2, RoundingMode.CEILING) : tipo.piso();
        if (valor.compareTo(limite) < 0) {
            valor = limite;
            origem += prevaleceSite ? " (elevado ao minimo do site)" : " (elevado ao piso)";
        }

        int prazo = duracaoMediaDias != null && duracaoMediaDias > 0
            ? Math.min(duracaoMediaDias, 9999) : tipo.prazoDias();
        return new Lance(valor.setScale(2, RoundingMode.HALF_UP), prazo, media, origem);
    }
}
