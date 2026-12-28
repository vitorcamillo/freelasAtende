package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class Freelas99LancePayload {

    private Freelas99LancePayload() {
    }

    static boolean pedeConfirmacao(String corpo) {
        if (corpo == null) return false;
        // Preserve percentuais soltos sem impedir a leitura dos demais escapes.
        String texto = URLDecoder.decode(corpo.replaceAll("%(?![0-9a-fA-F]{2})", "%25"),
            StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        return texto.contains("padraosuspeito") || texto.contains("padrao suspeito")
            || texto.contains("padrão suspeito");
    }

    static Map<String, Object> montar(Projeto projeto, Proposta proposta, int prazoDias, boolean nova) {
        BigDecimal valor = proposta.getValorProposto();
        if (valor == null || valor.signum() <= 0) {
            throw new IllegalArgumentException("O valor da proposta deve ser positivo.");
        }
        if (prazoDias < 1) {
            throw new IllegalArgumentException("O prazo deve ser de pelo menos um dia.");
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("idProjeto", String.valueOf(projeto.getId()));
        payload.put("isAdmin", false);
        payload.put("oferta", valor.setScale(2, RoundingMode.HALF_UP).toPlainString());
        payload.put("oferta_htmlid", "oferta");
        payload.put("duracaoEstimada", prazoDias);
        payload.put("duracaoEstimada_htmlid", "duracao-estimada");
        payload.put("proposta", proposta.getMensagem() != null ? proposta.getMensagem() : "");
        payload.put("proposta_htmlid", "proposta");
        payload.put("promover", false);
        payload.put("promover_htmlid", "highlight-bid");
        payload.put("novaProposta", nova);
        payload.put("valorMinimoCents", proposta.getValorMinimo() != null
            ? proposta.getValorMinimo().multiply(BigDecimal.valueOf(100)).intValue()
            : 0);
        payload.put("confirmarAcao", false);
        return payload;
    }
}
