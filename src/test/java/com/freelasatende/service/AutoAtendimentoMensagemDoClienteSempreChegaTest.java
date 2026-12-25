package com.freelasatende.service;

import com.freelasatende.model.dto.ConversaResumo;
import com.freelasatende.model.dto.MensagemConversa;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.StatusAcaoPendente;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Rascunho barrado ou IA fora do ar nunca escondem do operador que o cliente escreveu. */
class AutoAtendimentoMensagemDoClienteSempreChegaTest extends AutoAtendimentoServiceImplTestSupport {

    private static final String TRES_PERGUNTAS = "Oi, qual o prazo? Qual o orcamento? Qual a tecnologia?";

    @BeforeEach
    void conversaComMensagemNova() {
        when(scraperService.listarConversasInbox()).thenReturn(List.of(ConversaResumo.builder()
            .idConversa(7711L).idProjeto(8811L).nomeProjeto("Loja virtual").nomeCliente("Cliente")
            .idCliente(1L).idFreelancer(2L).build()));
        when(scraperService.listarMensagensConversa(7711L)).thenReturn(List.of(MensagemConversa.builder()
            .id(9101L).idConversa(7711L).texto("Consegue comecar esta semana?")
            .dataCriacaoMillis(1000L).enviadaPorMim(false).build()));
        when(telegramService.enviarAcaoPendenteComBotoes(anyString(), anyLong())).thenReturn(4321L);
    }

    @Test
    @DisplayName("Rascunho barrado vira card sem o texto, com o motivo, e a IA nao e chamada de novo")
    void rascunhoBarradoViraCardSemTexto() {
        respostaDaIa(TRES_PERGUNTAS);

        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);
        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);

        AcaoPendente card = unicoPendente();
        assertTrue(card.getPayloadJson().contains("\"mensagem\":\"\""), card.getPayloadJson());
        assertTrue(card.getPayloadJson().contains("Consegue comecar esta semana?"));
        assertTrue(card.getPayloadJson().contains("rascunho da IA barrado: "));
        assertFalse(card.getPayloadJson().contains("Qual o orcamento?"), "O texto barrado nao pode ir para o card");
        assertTrue(card.getResumo().contains("Rascunho da IA barrado"));
        verify(telegramService, times(1)).enviarAcaoPendenteComBotoes(anyString(), anyLong());
        verificarChamadasDaIa(1);
    }

    @Test
    @DisplayName("Card criado com a IA fora do ar ganha rascunho quando ela volta")
    void cardSemRascunhoGanhaTextoQuandoAIaVolta() {
        iaForaDoAr();
        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);
        AcaoPendente vazio = unicoPendente();
        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);
        verificarChamadasDaIa(1);

        reset(avaliadorIaService);
        respostaDaIa("Oi, consigo comecar esta semana sim. Te passo o proximo passo por aqui.");
        envelhecer(vazio);
        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);

        AcaoPendente novo = unicoPendente();
        assertTrue(novo.getPayloadJson().contains("consigo comecar esta semana sim"), novo.getPayloadJson());
        assertEquals(StatusAcaoPendente.REJEITADA,
            acaoPendenteRepository.findById(vazio.getId()).orElseThrow().getStatus());
        verify(telegramService, times(2)).enviarAcaoPendenteComBotoes(anyString(), anyLong());
    }

    @Test
    @DisplayName("Card vazio em que o operador ja escreveu nao e trocado pelo rascunho da IA")
    void textoDoOperadorNaoETrocado() {
        iaForaDoAr();
        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);
        AcaoPendente card = unicoPendente();
        autoAtendimentoService.reescreverAcao(card.getId(), "Oi, comeco na quinta e te aviso por aqui.", "Meu texto");
        envelhecer(card);

        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);

        assertEquals(card.getId(), unicoPendente().getId());
        assertTrue(unicoPendente().getPayloadJson().contains("comeco na quinta"));
        verificarChamadasDaIa(1);
    }

    private void respostaDaIa(String texto) {
        when(avaliadorIaService.sugerirRespostaConversa(any(Projeto.class), anyString(), anyString())).thenReturn(texto);
    }

    private void iaForaDoAr() {
        when(avaliadorIaService.sugerirRespostaConversa(any(Projeto.class), anyString(), anyString()))
            .thenThrow(new IllegalStateException("IA fora do ar"));
    }

    private void verificarChamadasDaIa(int vezes) {
        verify(avaliadorIaService, times(vezes))
            .sugerirRespostaConversa(any(Projeto.class), anyString(), anyString());
    }

    private AcaoPendente unicoPendente() {
        List<AcaoPendente> pendentes = acaoPendenteRepository.findByStatusOrderByDataCriacaoDesc(StatusAcaoPendente.PENDENTE);
        assertEquals(1, pendentes.size());
        return pendentes.get(0);
    }

    private void envelhecer(AcaoPendente acao) {
        AcaoPendente gravada = acaoPendenteRepository.findById(acao.getId()).orElseThrow();
        gravada.setDataAtualizacao(LocalDateTime.now().minusMinutes(6));
        acaoPendenteRepository.save(gravada);
    }
}
