package com.freelasatende.service.impl;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class WhatsappExportParserTest {
    @Test
    void formatosContinuacoesEAvisos() {
        var itens = WhatsappExportParser.ler("""
            \ufeff28/12/26, 10:15\u202fPM - Lua: primeira
            segunda
            28/12/2026 10:16 - aviso
            ignorada
            28/12/2026 10:17 - Lua: <Mídia oculta>
            28/12/2026 10:18 - Lua: foto.jpg (arquivo anexado)
            28/12/2026 10:19 - Lua: Você apagou esta mensagem
            28/12/2026 10:20 - Lua: Chamada de voz perdida
            28/12/2026 10:21 - Lua: Localização: mapa
            \u200e[28/12/2026, 22:22:32] Sol: teste\u00a0final
            31/02/2026 10:15 - Lua: data inválida
            """);
        assertEquals(3, itens.size());
        assertEquals(LocalDateTime.of(2026, 12, 28, 22, 15), itens.get(0).data());
        assertEquals("primeira\nsegunda", itens.get(0).texto());
        assertEquals("Sol", itens.get(1).autor());
        assertEquals("teste final", itens.get(1).texto());
        assertEquals(32, itens.get(1).data().getSecond());
        assertNull(itens.get(2).data());
    }
}
