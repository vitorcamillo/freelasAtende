package com.freelasatende.service.impl;

import com.freelasatende.model.dto.MensagemConversa;
import com.freelasatende.model.enums.PlataformaFreela;

import java.util.stream.Stream;

/** Regra unica de "ultima mensagem" para rascunho, aprovacao e auditoria. */
final class UltimaMensagemHelper {

    private UltimaMensagemHelper() {
    }

    /** O Freelancer.com.br nao informa data: no empate vale a ordem da pagina, da mais antiga para a mais nova. */
    static MensagemConversa maisRecente(Stream<MensagemConversa> mensagens) {
        return mensagens.reduce((atual, proxima) -> {
            int comparacao = Long.compare(data(proxima), data(atual));
            boolean ordemDaPagina = proxima.getPlataforma() == PlataformaFreela.FREELANCER_BR;
            return comparacao > 0 || (comparacao == 0 && ordemDaPagina) ? proxima : atual;
        }).orElse(null);
    }

    private static long data(MensagemConversa mensagem) {
        return mensagem.getDataCriacaoMillis() == null ? 0L : mensagem.getDataCriacaoMillis();
    }
}
