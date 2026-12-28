package com.freelasatende.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.freelasatende.model.enums.SituacaoLance.*;
import static com.freelasatende.service.impl.Freelas99ResultadoParser.parse;
import static org.junit.jupiter.api.Assertions.*;

class Freelas99ResultadoParserTest {
    private static final String ABERTA = "<div class='info-adicionais'></div>";
    private static final String VENCEDOR = ABERTA + """
        <div class="info-usuario freelancer"><div class="info-usuario-nome">
          <a href="/user/fulano_silva/?x=1">Fulano</a></div></div>
        """;

    @Test
    void vencedorTemPrioridade() {
        assertEquals(GANHO, parse(VENCEDOR, "FULANO_SILVA"));
        assertEquals(PERDIDO, parse(VENCEDOR, "outro"));
        assertThrows(IllegalStateException.class, () -> parse(VENCEDOR, " "));
        assertThrows(IllegalStateException.class, () -> parse(VENCEDOR, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Concluído", "Fechado", "Encerrado"})
    void semVencedor(String texto) {
        assertEquals(ENCERRADO, parse(ABERTA + "<button class='btn status-4'>" + texto + "</button>", "eu"));
    }

    @Test
    void andamentoPermiteIdentificarVencedorDepois() {
        String andamento = "<button class='status-4'>Em andamento</button>";
        assertEquals(ABERTO, parse(andamento, "fulano_silva"));
        assertEquals(GANHO, parse(andamento + VENCEDOR, "fulano_silva"));
    }

    @Test
    void demaisPaginas() {
        assertEquals(CANCELADO, parse(ABERTA + "<button class='status-5'>Cancelado</button>", "eu"));
        assertEquals(ABERTO, parse(ABERTA, "eu"));
        assertThrows(IllegalStateException.class, () -> parse("<form>Login</form>", "eu"));
        assertThrows(IllegalStateException.class, () -> parse(null, "eu"));
    }
}
