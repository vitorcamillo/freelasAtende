package com.freelasatende.model.dto;

import java.math.BigDecimal;

/** Dados da pagina de lance do 99Freelas; media e duracao so aparecem com propostas suficientes. */
public record PaginaLance(BigDecimal media, Integer duracaoMediaDias, boolean temProposta,
                          BigDecimal ofertaAtual, boolean formularioPresente) {
}
