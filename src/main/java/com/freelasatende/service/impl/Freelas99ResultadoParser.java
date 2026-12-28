package com.freelasatende.service.impl;

import com.freelasatende.model.enums.SituacaoLance;
import org.jsoup.Jsoup;

import static com.freelasatende.model.enums.SituacaoLance.*;

final class Freelas99ResultadoParser {
    private Freelas99ResultadoParser() {}

    static SituacaoLance parse(String html, String perfil) {
        var doc = Jsoup.parse(html == null ? "" : html);
        var vencedor = doc.selectFirst(".info-usuario.freelancer .info-usuario-nome a[href^=/user/]");
        if (vencedor != null) {
            String slug = vencedor.attr("href").substring(6).split("[/?#]", 2)[0];
            if (perfil == null || perfil.isBlank() || slug.isBlank()) {
                throw new IllegalStateException("Perfil ou vencedor ausente");
            }
            return slug.equalsIgnoreCase(perfil.strip()) ? GANHO : PERDIDO;
        }
        String status = doc.select("button[class*=status-]").text();
        if (status.contains("Cancelado")) return CANCELADO;
        if (status.contains("Em andamento")) return ABERTO;
        if (status.contains("Concluído")
            || status.contains("Fechado") || status.contains("Encerrado")) return ENCERRADO;
        if (doc.selectFirst(".info-adicionais") != null) return ABERTO;
        throw new IllegalStateException("Pagina do projeto nao reconhecida");
    }
}
