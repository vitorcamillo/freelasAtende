package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.TipoServico;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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

    /** "Landing page para aplicativo": o pedido e a pagina; o app so diz do que ela trata. */
    private static final Pattern PAGINA_SOBRE_APP = palavras(
        "(sites?|websites?|landing pages?|lading pages?|paginas?)(?: (?!e |com |ou |mais )[\\w-]+){0,3}?"
            + " (?:para|de|do|sobre)(?: (?:o|um|meu|nosso|novo))* (?:aplicativos?|apps?)"
            + "(?:(?: e | ou |, ?| ?/ ?| )(?:mobile|android|ios|flutter|react native))*");
    private static final Pattern CONVERSAO = palavras(
        "transformar|transformacao|converter|conversao|migrar|migracao|portar|virar|passar");

    private static final List<Pattern> SINAIS = List.of(
        palavras("painel|dashboard|area administrativa"),
        palavras("login|cadastro de usuarios?|area do cliente"),
        palavras("pagamentos?|gateway|checkout|assinaturas?"),
        palavras("agendamentos?|agenda|reservas?"),
        palavras("importacao|importar|uploads?|exportacao|exportar"),
        palavras("tempo real|notificacoes"),
        palavras("relatorios?|graficos?"),
        palavras("integracao|integracoes|apis?|webhooks?"),
        palavras("perfis|permissoes|multiusuario|multi-tenant"),
        palavras("offline|sincronizacao"),
        palavras("chat"),
        palavras("mapas?|geolocalizacao|rastreamento"),
        palavras("3d|webgl|realidade aumentada"),
        palavras("estoque|financeiro|crm|erp"));

    private ClassificadorTipoServico() {
    }

    static Optional<TipoServico> classificar(Projeto p) {
        if (p == null) return Optional.empty();
        // So o titulo: na descricao, uma palavra solta ("erro", "site") daria o preco errado.
        return classificarTexto(p.getTitulo());
    }

    static TipoServico referencia(Projeto p, boolean comMedia) {
        if (p == null) return TipoServico.SITE;
        TipoServico base = classificar(p).orElseGet(() -> {
            var tipos = citados(normalizar(p.getTitulo()));
            if (tipos.contains(TipoServico.APLICATIVO)) return TipoServico.APLICATIVO;
            var porPiso = Comparator.comparing(TipoServico::piso);
            return (comMedia ? tipos.stream().min(porPiso) : tipos.stream().max(porPiso))
                .orElse(TipoServico.SITE);
        });
        // Escopo grande so encarece: ajuste segue ajuste e aplicativo nunca cai para o piso de sistema.
        if (comMedia || (base != TipoServico.SITE && base != TipoServico.AUTOMACAO)) return base;

        String texto = normalizar((p.getTitulo() + " " + p.getDescricao()).replaceAll("<[^>]+>", " "));
        int grupos = 0;
        for (Pattern sinal : SINAIS) {
            if (sinal.matcher(texto).find() && ++grupos == 4) return TipoServico.SISTEMA;
        }
        return base;
    }

    private static List<TipoServico> citados(String titulo) {
        String normalizado = CONVERSAO.matcher(titulo).find() ? titulo
            : PAGINA_SOBRE_APP.matcher(titulo).replaceAll("$1");
        List<TipoServico> tipos = new ArrayList<>();
        if (APLICATIVO.matcher(normalizado).find()) tipos.add(TipoServico.APLICATIVO);
        if (AUTOMACAO.matcher(normalizado).find()) tipos.add(TipoServico.AUTOMACAO);
        if (SISTEMA.matcher(normalizado).find()) tipos.add(TipoServico.SISTEMA);
        if (SITE.matcher(normalizado).find()) tipos.add(TipoServico.SITE);
        return tipos;
    }

    private static String normalizar(String texto) {
        return texto == null ? "" : Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("(?U)\\s+", " ");
    }

    private static Pattern palavras(String alternativas) {
        return Pattern.compile("\\b(?:" + alternativas + ")\\b", Pattern.UNICODE_CHARACTER_CLASS);
    }

    private static Optional<TipoServico> classificarTexto(String texto) {
        String normalizado = normalizar(texto);
        // Ajuste e o servico pedido; site, app ou API no titulo so dizem onde ele acontece.
        if (AJUSTE.matcher(normalizado).find()) {
            // "Criar app para rastrear bugs" nao e ajuste: na duvida, o tipo fica indefinido.
            return CRIACAO.matcher(normalizado).find() ? Optional.empty() : Optional.of(TipoServico.AJUSTE);
        }
        List<TipoServico> tipos = citados(normalizado);
        return tipos.size() == 1 ? Optional.of(tipos.get(0)) : Optional.empty();
    }
}
