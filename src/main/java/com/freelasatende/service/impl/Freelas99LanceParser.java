package com.freelasatende.service.impl;

import com.freelasatende.model.dto.PaginaLance;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Freelas99LanceParser {

    private static final Pattern MEDIA = Pattern.compile("Valor médio das propostas: *R[$] *([0-9.]+,[0-9]{2})");
    private static final Pattern DURACAO = Pattern.compile("Duração média estimada: *([0-9]+) dias?");

    private Freelas99LanceParser() {
    }

    static PaginaLance parse(String html) {
        Element lance = html == null ? null : Jsoup.parse(html).selectFirst(".bid");
        if (lance == null) {
            return new PaginaLance(null, null, false, null, false);
        }

        String informacao = lance.select(".generic.information").text();
        Matcher media = MEDIA.matcher(informacao);
        Matcher duracao = DURACAO.matcher(informacao);
        BigDecimal oferta = valor(lance.select("input#oferta").attr("value"));
        return new PaginaLance(
            media.find() ? valor(media.group(1)) : null,
            duracao.find() ? Integer.valueOf(duracao.group(1)) : null,
            "Melhorar proposta".equals(lance.select("h2.title").text()),
            oferta != null && oferta.signum() != 0 ? oferta : null,
            lance.selectFirst("#btnConcluirEnvioProposta") != null
        );
    }

    private static BigDecimal valor(String texto) {
        try {
            return new BigDecimal(texto.trim().replace(".", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
