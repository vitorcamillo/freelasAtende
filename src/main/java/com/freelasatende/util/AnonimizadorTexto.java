package com.freelasatende.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class AnonimizadorTexto {
    private static final Pattern LINK = Pattern.compile("(?i)(?:https?://|www\\.)\\S++"
        + "|(?<![\\w@.-])(?:[a-z0-9-]{1,63}+\\.){0,4}[a-z0-9-]{2,63}+\\.(?:com|net|org|me|app|dev|io|br|co|site|online|store|shop|link)(?:\\.br)?(?![\\w-])(?:/\\S*+)?");
    private static final Pattern LINK_CONTATO = Pattern.compile(
        "(?i)(?:https?://)?(?:www\\.)?(?:wa\\.(?:me|link)|(?:[a-z0-9-]{1,63}+\\.)*whatsapp\\.com|t\\.me|telegram\\.me)/\\S++");
    private static final Pattern EMAIL = Pattern.compile("(?<![\\w.%+-])[\\w.%+-]++@[\\w.-]++", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern DOCUMENTO = Pattern.compile(
        "(?<!\\d)(?:\\d{2}\\.?\\d{3}\\.?\\d{3}/?\\d{4}|\\d{3}\\.?\\d{3}\\.?\\d{3})-?\\d{2}(?!\\d)");
    private static final Pattern TELEFONE = Pattern.compile(
        "\\+\\d(?:[ .()-]{0,3}\\d){7,14}(?!\\d)|\\(\\d{3}\\)[ .-]?\\d{3}[ .-]?\\d{4}(?!\\d)|(?<!\\d)(?:\\+?55[ .-]?)?(?:\\(?\\d{2}\\)?[ .-]?)?\\d{4,5}[ .-]?\\d{4}(?!\\d)");
    private static final Pattern PERFIL = Pattern.compile("@[\\p{L}\\d_.-]++");
    private static final Pattern SAUDACAO = Pattern.compile(
        "(?m)(^|(?<=[.!?]))(\\h*+(?iu:oi|ol[aá]|opa|bom dia|boa tarde|boa noite|obrigado|valeu)"
        + "(?:,\\h*+|\\h++))(?!(?i:tudo)\\b)\\p{L}++(?:\\h++(?:(?:d[aeo]s?|e)\\h++)?(?:\\p{Lu}\\p{L}*+|\\p{Ll}++(?=[,!.?]))){0,3}(?=[,!.?]|$|(?i: tudo\\b))");
    private static final Pattern BLOQUEADO = Pattern.compile(
        "\\b(?:whatsapp|whats|wpp|zap|telegram|pix|telefone|celular|e-mail|email|instagram|por\\s++fora|paypal|"
        + "fora\\s++d[ao]\\s++(?:plataforma|site|workana|99\\s?freelas)|(?:por|via)\\s++transferencia|transferencia\\s++bancaria)\\b");

    private AnonimizadorTexto() {}

    public static String mascarar(String texto, String... nomes) {
        if (texto == null) return "";
        String s = LINK.matcher(RedatorSegredos.mascarar(texto)).replaceAll(
            link -> LINK_CONTATO.matcher(link.group()).matches()
                || BLOQUEADO.matcher(normalizar(link.group())).find() ? "[contato]" : "[link]");
        s = EMAIL.matcher(s).replaceAll("[contato]");
        s = DOCUMENTO.matcher(s).replaceAll("[documento]");
        s = TELEFONE.matcher(s).replaceAll("[contato]");
        s = PERFIL.matcher(s).replaceAll("[contato]");
        if (nomes != null) {
            for (String nome : nomes) {
                if (nome == null || nome.isBlank()) continue;
                String completo = nome.strip();
                s = ocultar(s, completo);
                if (completo.contains(" ")) s = ocultar(s, completo.split("\\s+", 2)[0]);
            }
        }
        return SAUDACAO.matcher(s).replaceAll("$2[cliente]");
    }

    private static String ocultar(String texto, String nome) {
        if (nome.codePoints().filter(Character::isLetter).limit(3).count() < 3) return texto;
        return texto.replaceAll("(?iu)(?<!\\[)\\b" + Pattern.quote(nome) + "\\b", "[cliente]");
    }

    public static boolean ensinavel(String mascarado) {
        return mascarado != null && mascarado.length() >= 15 && mascarado.length() <= 900
            && semContatoOuSegredo(mascarado);
    }

    public static boolean semContatoOuSegredo(String mascarado) {
        if (mascarado == null) return false;
        String s = normalizar(mascarado);
        return !s.contains("[contato]") && !s.contains("[documento]") && !s.contains("***")
            && !BLOQUEADO.matcher(s).find();
    }

    private static String normalizar(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}++", "").toLowerCase(Locale.ROOT);
    }

    public static String chave(String texto) {
        return texto == null ? "" : normalizar(texto).replaceAll("[^\\p{L}\\p{N}]++", " ").trim();
    }
}
