package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.repository.AcaoPendenteRepository;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Card de conversa criado com a IA fora do ar: ele chega ao operador sem texto, e o sistema volta a
 * pedir o rascunho de tempos em tempos. So enquanto o operador nao mexeu nele: texto, nota ou
 * observacao do operador nunca sao trocados.
 */
final class CardSemRascunho {

    private static final Duration INTERVALO = Duration.ofMinutes(5);

    private CardSemRascunho() {
    }

    static boolean deveTentarDeNovo(ObjectMapper objectMapper, AcaoPendente card) {
        return AutoAtendimentoPayloadHelper.extrairMensagemPayloadSeguro(objectMapper, card.getPayloadJson()).isBlank()
            && (card.getObservacaoUsuario() == null || card.getObservacaoUsuario().isBlank())
            && (card.getDataAtualizacao() == null
                || card.getDataAtualizacao().isBefore(LocalDateTime.now().minus(INTERVALO)));
    }

    /** A IA falhou de novo: fica o mesmo card, e a data segura a proxima tentativa. */
    static void marcarTentativa(AcaoPendenteRepository repositorio, AcaoPendente card) {
        GravacaoAcaoPendente.transicao(repositorio, card, StatusAcaoPendente.PENDENTE, StatusAcaoPendente.PENDENTE);
    }

    /** Tira do caminho o card vazio; nao mexe se o operador escreveu nele enquanto a IA respondia. */
    static boolean encerrar(AcaoPendenteRepository repositorio, AcaoPendente card, String motivo) {
        return GravacaoAcaoPendente.encerrarIntocada(repositorio, card, StatusAcaoPendente.REJEITADA, motivo);
    }
}
