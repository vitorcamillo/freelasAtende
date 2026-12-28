package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.TipoServico;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

final class ClassificadorTipoServico {

    private static final Pattern AJUSTE = palavras(
        "ajustes?|ajustar|correcao|correcoes|corrigir|bugs?|erros?|(?<!\\bde )manutencao|configurar|configuracao|"
            + "instalacao|instalar|publicar|refatorar|atualizacao|alteracao|alteracoes|code review");
    private static final Pattern CRIACAO = palavras(
        "criar|criacao|desenvolver|desenvolvimento|construir|construcao|novo|nova");
    private static final Pattern APLICATIVO = palavras(
        "(?<!\\bweb )apps?(?! web\\b)|aplicativos?|android|ios|flutter|react native|mobile");
    private static final Pattern AUTOMACAO = palavras(
        "automacao|automacoes|automatizacao|automatizar|bots?|robos?|scraping|integracao|integracoes|apis?|n8n|chatbots?");
    private static final Pattern SISTEMA = palavras(
        "sistemas?|plataformas?|saas|painel|dashboard|crm|erp|marketplace|web app|app web|pwa");
    private static final Pattern SITE = palavras(
        "sites?|websites?|landing pages?|lading pages?|wordpress|paginas?|blog|loja virtual|e-commerce|institucional");

    private ClassificadorTipoServico() {
    }

    static Optional<TipoServico> classificar(Projeto p) {
        if (p == null) return Optional.empty();
        // So o titulo: na descricao, uma palavra solta ("erro", "site") daria o preco errado.
        return classificarTexto(p.getTitulo());
    }

    private static Pattern palavras(String alternativas) {
        return Pattern.compile("\\b(?:" + alternativas + ")\\b", Pattern.UNICODE_CHARACTER_CLASS);
    }

    private static Optional<TipoServico> classificarTexto(String texto) {
        if (texto == null || texto.isBlank()) return Optional.empty();
        String normalizado = Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("(?U)\\s+", " ");
        if (AJUSTE.matcher(normalizado).find()) {
            // "Criar app para rastrear bugs" nao e ajuste: na duvida, o operador decide o preco.
            return CRIACAO.matcher(normalizado).find() ? Optional.empty() : Optional.of(TipoServico.AJUSTE);
        }
        TipoServico tipo = null;
        if (APLICATIVO.matcher(normalizado).find()) tipo = TipoServico.APLICATIVO;
        if (AUTOMACAO.matcher(normalizado).find()) {
            if (tipo != null) return Optional.empty();
            tipo = TipoServico.AUTOMACAO;
        }
        if (SISTEMA.matcher(normalizado).find()) {
            if (tipo != null) return Optional.empty();
            tipo = TipoServico.SISTEMA;
        }
        if (SITE.matcher(normalizado).find()) {
            if (tipo != null) return Optional.empty();
            tipo = TipoServico.SITE;
        }
        return Optional.ofNullable(tipo);
    }
}
