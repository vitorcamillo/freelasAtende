package com.freelasatende.service.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WhatsappExportParser {
    public record Mensagem(LocalDateTime data, String autor, String texto) {}

    private static final Pattern CABECALHO = Pattern.compile(
        "(?i)^\\[?(\\d{1,2})/(\\d{1,2})/(\\d{4}|\\d{2}),? +"
        + "(\\d{1,2}):(\\d{2})(?::(\\d{2}))? *+(AM|PM)?(?:\\] *| *- *)");
    private static final Pattern DESCARTAR = Pattern.compile(
        "(?iu)^(?:<?(?:m[ií]dia (?:omitida|oculta)|media omitted|(?:imagem|foto|figurinha|mensagem de voz) omitida|(?:v[ií]deo|[aá]udio|documento) omitido)|(?:esta )?mensagem (?:foi )?apagada|"
        + "voc[eê] apagou esta mensagem|localiza[cç][aã]o\\b|"
        + "(?:chamada|liga[cç][aã]o)(?: de (?:voz|v[ií]deo))? (?:perdida|não atendida)|missed (?:voice |video )?call)");

    private WhatsappExportParser() {}

    public static List<Mensagem> ler(String texto) {
        var saida = new ArrayList<Mensagem>();
        String autor = null;
        LocalDateTime data = null;
        var corpo = new StringBuilder();
        var linhas = texto.replace("\u200e", "").replace("\u200f", "").replace("\ufeff", "")
            .replace('\u202f', ' ').replace('\u00a0', ' ').lines().iterator();
        while (linhas.hasNext()) {
            String linha = linhas.next();
            Matcher m = CABECALHO.matcher(linha);
            if (!m.find()) {
                if (autor != null) corpo.append('\n').append(linha);
                continue;
            }
            adicionar(saida, data, autor, corpo);
            corpo.setLength(0);
            autor = null;
            int fim = linha.indexOf(": ", m.end());
            if (fim <= m.end()) continue;
            String nome = linha.substring(m.end(), fim).strip();
            String inicio = linha.substring(fim + 2).strip();
            if (nome.isEmpty() || DESCARTAR.matcher(inicio).find()
                    || inicio.endsWith("(arquivo anexado)")) continue;
            autor = nome;
            data = data(m);
            corpo.append(inicio);
        }
        adicionar(saida, data, autor, corpo);
        return saida;
    }

    private static void adicionar(List<Mensagem> saida, LocalDateTime data, String autor, StringBuilder corpo) {
        if (autor != null && !corpo.isEmpty()) saida.add(new Mensagem(data, autor, corpo.toString().strip()));
    }

    private static LocalDateTime data(Matcher m) {
        try {
            int ano = Integer.parseInt(m.group(3));
            int hora = Integer.parseInt(m.group(4));
            if (m.group(7) != null) {
                if (hora < 1 || hora > 12) return null;
                hora = hora % 12 + ("PM".equalsIgnoreCase(m.group(7)) ? 12 : 0);
            }
            return LocalDateTime.of(m.group(3).length() == 2 ? ano + 2000 : ano,
                Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)), hora,
                Integer.parseInt(m.group(5)), m.group(6) == null ? 0 : Integer.parseInt(m.group(6)));
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }
}
