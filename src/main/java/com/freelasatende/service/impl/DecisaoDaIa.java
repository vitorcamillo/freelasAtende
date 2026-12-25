package com.freelasatende.service.impl;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

record DecisaoDaIa(boolean aceita, String motivo) {
    private static final Pattern CANDIDATA = Pattern.compile(
        "(?U)(?:^[\\p{L}\\p{M}]+\\b|\\b[\\p{L}\\p{M}]+\\b(?=\\s*[-–:]))");

    private static final Pattern ALTERNATIVAS = Pattern.compile(
        "(?iu)^(sim|nao)\\s*(?:/|\\bou\\b)\\s*(sim|nao)\\b");

    static DecisaoDaIa extrair(String resposta) {
        String texto = resposta == null ? "" : resposta.strip();
        String normalizado = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        if (ALTERNATIVAS.matcher(normalizado).find()) {
            return null;
        }
        Matcher matcher = CANDIDATA.matcher(texto);
        DecisaoDaIa decisao = null;
        boolean abriuResposta = false;
        while (matcher.find()) {
            String palavra = Normalizer.normalize(matcher.group(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
            if (!palavra.equals("SIM") && !palavra.equals("NAO")) {
                continue;
            }
            boolean aceita = palavra.equals("SIM");
            if (decisao != null) {
                // Depois de "SIM - ...", um "prazo não: ..." no meio da frase e motivo, nao outra decisao.
                if (decisao.aceita() != aceita && (!abriuResposta || iniciaLinha(texto, matcher.start()))) {
                    return null;
                }
                continue;
            }
            String resto = texto.substring(matcher.end());
            abriuResposta = matcher.start() == 0 && resto.matches("(?s)\\s*[-–—:.,;!].*");
            String motivo = resto.replaceFirst("^\\s*[-–—:.,;!]?", "").strip();
            decisao = new DecisaoDaIa(aceita, motivo.isEmpty() ? null : motivo);
        }
        return decisao;
    }

    private static boolean iniciaLinha(String texto, int posicao) {
        int quebra = texto.lastIndexOf('\n', posicao);
        return texto.substring(quebra + 1, posicao).isBlank();
    }
}
