package com.freelasatende.service.impl;

import com.freelasatende.model.dto.PaginaLance;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class Freelas99LanceParserTest {

    private static final String INFORMACAO = """
        <div class="generic information">Valor médio das propostas: <b>R$&nbsp;1.509,97</b>
        <br> Duração média estimada: <b>13 dias</b></div>
        """;

    @Test
    void leMediasEOfertaAoMelhorarProposta() {
        String html = "<div class='bid'>" + INFORMACAO + """
            <h2 class="title">Melhorar proposta</h2>
            <input id="oferta" value="1.080,00">
            <button id="btnConcluirEnvioProposta"></button></div>
            """;
        assertEquals(new PaginaLance(new BigDecimal("1509.97"), 13, true, new BigDecimal("1080.00"), true),
            Freelas99LanceParser.parse(html));
    }

    @Test
    void aceitaUmDiaNoSingular() {
        String html = "<div class='bid'>" + INFORMACAO.replace("13 dias", "1 dia") + "</div>";
        assertEquals(Integer.valueOf(1), Freelas99LanceParser.parse(html).duracaoMediaDias());
    }

    @Test
    void ignoraMediaEFormularioExternosAoEnviarPropostaSemMedia() {
        String html = INFORMACAO + """
            <button id="btnConcluirEnvioProposta"></button>
            <div class="bid"><h2 class="title">Enviar proposta</h2>
            <input id="oferta" value="0,00"></div>
            """;
        assertEquals(new PaginaLance(null, null, false, null, false), Freelas99LanceParser.parse(html));
    }

    @Test
    void aceitaHtmlNuloOuSemLance() {
        PaginaLance vazia = new PaginaLance(null, null, false, null, false);
        assertEquals(vazia, Freelas99LanceParser.parse(null));
        assertEquals(vazia, Freelas99LanceParser.parse(INFORMACAO + """
            <h2 class="title">Melhorar proposta</h2><input id="oferta" value="50,00">
            <button id="btnConcluirEnvioProposta"></button>
            """));
    }
}
