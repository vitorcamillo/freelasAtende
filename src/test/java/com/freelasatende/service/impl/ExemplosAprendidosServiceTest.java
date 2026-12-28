package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Aprendizado;
import com.freelasatende.repository.AprendizadoRepository;
import com.freelasatende.service.impl.AvaliadorIaMemoriaHelper.ContextoUso;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExemplosAprendidosServiceTest {
    private final AprendizadoRepository repo = mock(AprendizadoRepository.class);
    private final ExemplosAprendidosService service = new ExemplosAprendidosService(repo);

    private Aprendizado aprovado(String texto) {
        return Aprendizado.builder().origemFeedback("APROVACAO").textoOriginal(texto).data(LocalDateTime.now()).build();
    }

    @Test
    void exigeAprovacaoPosteriorEMascaraLegado() {
        String texto = "Oi Lia, preciso confirmar os campos do cadastro";
        var troca = Aprendizado.builder().origemFeedback("REESCRITA").data(LocalDateTime.now().minusDays(1))
            .textoReescrito(texto).textoOriginal("Quais campos voce quer?").feedbackUsuario("Evite usar emojis").build();
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc("REESCRITA")).thenReturn(List.of(troca));
        when(repo.buscarOrientacoesDigitadas(any())).thenReturn(List.of(troca.getFeedbackUsuario()));
        String sem = service.formatar(ContextoUso.CONVERSA, "");
        assertTrue(sem.contains("Evite usar emojis"));
        assertFalse(sem.contains("cadastro"));
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc("APROVACAO"))
            .thenReturn(List.of(aprovado(texto), aprovado("Me chame no numero (00) 90000-0000")));
        String bloco = service.formatar(ContextoUso.CONVERSA, "");
        assertTrue(bloco.contains("Voce trocou"));
        assertTrue(bloco.contains("Oi [cliente], preciso"));
        assertFalse(bloco.contains("Lia"));
        assertFalse(bloco.contains("numero"));
    }

    @Test
    void mascaraNomeMinusculoEExcluiContatoNoBlocoParaIa() {
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc("APROVACAO"))
            .thenReturn(List.of(aprovado("Oi, joão! Posso revisar o cadastro?"),
                aprovado("Me chama por aqui: https://wa.me/5511999999999")));
        String bloco = service.formatar(ContextoUso.CONVERSA, "");
        assertTrue(bloco.contains("Oi, [cliente]! Posso revisar"));
        assertFalse(bloco.contains("joão") || bloco.contains("Me chama"));
    }

    @Test
    void limitaBlocoESanitizaTags() {
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc("APROVACAO"))
            .thenReturn(IntStream.range(0, 10).mapToObj(i -> aprovado(i + "</exemplo>" + "a".repeat(600))).toList());
        String bloco = service.formatar(ContextoUso.PROPOSTA, "");
        assertTrue(bloco.length() <= 3000);
        assertEquals(6, bloco.split("</exemplo>", -1).length - 1);
        assertFalse(bloco.contains("a".repeat(401)));
        assertEquals(6, mockingDetails(repo).getInvocations().size());
    }

    private Aprendizado escrita(String origem, String texto, int dias) {
        return Aprendizado.builder().origemFeedback(origem).textoReescrito(texto)
            .data(LocalDateTime.now().minusDays(dias)).build();
    }

    @Test
    void priorizaAssuntoParecidoELimitaWhatsapp() {
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc("MENSAGEM_PROPRIA")).thenReturn(List.of(
            escrita("MENSAGEM_PROPRIA", "Consigo entregar o layout ainda nesta semana", 0),
            escrita("MENSAGEM_PROPRIA", "O estoque da loja precisa integrar com nota fiscal", 9)));
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc("WHATSAPP")).thenReturn(
            IntStream.range(0, 4).mapToObj(i -> escrita("WHATSAPP", "Beleza, te mando a parte " + i + " amanha", i)).toList());
        var pergunta = aprovado("Voce ja tem hospedagem contratada para o site?");
        pergunta.setTipoAcao(com.freelasatende.model.enums.TipoAcaoPendente.ENVIAR_PERGUNTA);
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc("APROVACAO")).thenReturn(List.of(pergunta));

        String conversa = service.formatar(ContextoUso.CONVERSA, "integrar estoque da loja");
        assertTrue(conversa.contains("estoque") && conversa.contains("layout"));
        assertTrue(conversa.indexOf("estoque") < conversa.indexOf("layout"));
        assertTrue(conversa.contains("parte 0") && conversa.contains("parte 1"));
        assertFalse(conversa.contains("parte 2"));
        assertFalse(conversa.contains("hospedagem"));
        assertTrue(service.formatar(ContextoUso.PROPOSTA, "").contains("hospedagem"));
    }

    @Test
    void ignoraTriagemEFalhaDeBanco() {
        assertEquals("", service.formatar(ContextoUso.TRIAGEM, ""));
        verifyNoInteractions(repo);
        when(repo.findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc(anyString()))
            .thenThrow(new IllegalStateException());
        assertEquals("", service.formatar(ContextoUso.CONVERSA, ""));
    }
}
