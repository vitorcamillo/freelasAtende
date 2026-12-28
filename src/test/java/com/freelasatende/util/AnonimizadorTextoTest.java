package com.freelasatende.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AnonimizadorTextoTest {
    @Test
    void preservaValoresESaudacoesSemNome() {
        String trecho = "Oi! Gostei do projeto 731234. Oi, tudo bem? R$ 1.200,00 em 15 dias";
        assertEquals(trecho, AnonimizadorTexto.mascarar(trecho));
        assertEquals("Olá, [cliente] tudo bem? Valeu [cliente]!", AnonimizadorTexto.mascarar("Olá, Lia tudo bem? Valeu Bia!"));
        assertEquals("[cliente] e [cliente]", AnonimizadorTexto.mascarar("Lia Lua e LIA", "Lia Lua"));
        assertEquals("ola 123", AnonimizadorTexto.chave(" OLÁ...123!"));
        assertEquals("", AnonimizadorTexto.mascarar(null));
    }

    @Test
    void mascaraSobrenomeMinusculoSemApagarSaudacao() {
        assertEquals("Oi, [cliente]! Oi, tudo certo?",
            AnonimizadorTexto.mascarar("Oi, joao silva! Oi, tudo certo?"));
    }

    @Test
    void naoAprendeLinksDeContatoOuPagamento() {
        for (String link : new String[]{"https://paypal.me/fulano", "https://instagram.com/fulano",
            "https://web.whatsapp.com/send?phone=5511999999999", "https://wa.link/abc123", "wa.link/abc123"}) {
            String texto = AnonimizadorTexto.mascarar("Pode falar por aqui: " + link);
            assertEquals("Pode falar por aqui: [contato]", texto);
            assertFalse(AnonimizadorTexto.ensinavel(texto));
        }
    }

    @Test
    void bloqueiaDadosEContatos() {
        assertEquals("[link] [contato] [documento] [documento] [contato] [contato]",
            AnonimizadorTexto.mascarar("www.example.invalid a@example.invalid 000.000.000-00 00000000000000 +55 (00) 90000-0000 @teste"));
        for (String dado : new String[]{"PÍX", "por fora", "e-mail", "zap", "00000000", "***", "00000000000"}) {
            assertFalse(AnonimizadorTexto.ensinavel(AnonimizadorTexto.mascarar("Vamos combinar agora " + dado)));
        }
        for (String dado : new String[]{"fora da plataforma", "por transferência", "no paypal"}) {
            assertFalse(AnonimizadorTexto.ensinavel("Podemos fechar o pagamento " + dado));
        }
        assertTrue(AnonimizadorTexto.ensinavel("Faço a transferência dos dados do Node.js antigo"));
        assertEquals("Olá, [cliente]! Veja [link] ou [contato]",
            AnonimizadorTexto.mascarar("Olá, Ana Paula! Veja minhaloja.com.br/x ou wa.me/1"));
        assertEquals("Olá, [cliente]! Veja [link] ou ligue [contato] ou [contato]",
            AnonimizadorTexto.mascarar("Olá, Maria da Silva! Veja loja.exemplo.com.br ou ligue +1 (212) 555-0100 ou (212) 555-0100"));
        assertTrue(AnonimizadorTexto.ensinavel("O pixel funciona normalmente"));
        assertFalse(AnonimizadorTexto.ensinavel("a".repeat(901)));
    }
}
