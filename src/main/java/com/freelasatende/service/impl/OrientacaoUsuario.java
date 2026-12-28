package com.freelasatende.service.impl;

import com.freelasatende.model.enums.MotivoAprendizado;
import com.freelasatende.util.AnonimizadorTexto;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public final class OrientacaoUsuario {
    /** Trechos que so existem nos textos fixos dos botoes do Telegram e do painel. */
    private static final List<String> BOTOES = List.of(
        "reescreva a mensagem atual criando uma alternativa diferente",
        "reescreva a mensagem atual com tom mais humano direto e natural",
        "reescreva a mensagem atual em no maximo 350 caracteres",
        "reescreva dizendo cada coisa uma unica vez");

    private OrientacaoUsuario() {}

    public static Optional<String> livre(String feedback) {
        if (feedback == null) return Optional.empty();
        String texto = feedback.replaceAll("\\s+", " ").trim()
            .replaceFirst("(?iu)^orienta[cç][aã]o de ensino: *", "");
        String chave = AnonimizadorTexto.chave(texto);
        if (texto.length() < 6 || BOTOES.stream().anyMatch(chave::contains)
            || Arrays.stream(MotivoAprendizado.values()).anyMatch(m -> m.name().equalsIgnoreCase(texto))) {
            return Optional.empty();
        }
        return Optional.of(texto);
    }
}
