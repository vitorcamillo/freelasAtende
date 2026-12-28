package com.freelasatende.service.impl;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OrientacaoUsuarioTest {
    @Test
    void distingueOrientacaoDeBotao() {
        assertEquals("Evite emojis", OrientacaoUsuario.livre(" Orientação de ensino: Evite   emojis ").orElseThrow());
        assertTrue(OrientacaoUsuario.livre("O texto ficou robotico. Reescreva a mensagem atual com tom mais humano, direto e natural, sem parecer template").isEmpty());
        assertTrue(OrientacaoUsuario.livre("O texto ficou robótico, use exemplos do projeto").isPresent());
        assertTrue(OrientacaoUsuario.livre("Reescreva a mensagem atual sem emojis").isPresent());
        assertTrue(OrientacaoUsuario.livre("Sem oi").isPresent());
        assertTrue(OrientacaoUsuario.livre("FORA_DO_TOM").isEmpty());
        assertEquals("curto", OrientacaoUsuario.livre("curto").orElseThrow());
    }
}
