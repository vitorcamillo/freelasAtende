package com.freelasatende.service;

import com.freelasatende.model.dto.ConversaResumo;
import com.freelasatende.model.dto.MensagemConversa;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.StatusMensagemCliente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.service.impl.MarketplaceAdapterErrorType;
import com.freelasatende.service.impl.MarketplaceAdapterException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** O que ja saiu para o cliente nunca volta para a fila, e o que o operador aprovou sai. */
class AutoAtendimentoEnvioUnicoTest extends AutoAtendimentoServiceImplTestSupport {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    @DisplayName("Acao aprovada enquanto a IA reescrevia continua EXECUTADA e nao sai duas vezes")
    void reescritaLentaNaoReabreAcaoAprovada() {
        habilitarEscritaRealMockada();
        AcaoPendente acao = pergunta("Oi, voce consegue confirmar o prazo ideal?");
        when(avaliadorIaService.reescreverRascunhoComOrientacao(anyString(), anyString(), anyString()))
            .thenAnswer(invocacao -> {
                autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");
                return "Oi, qual prazo voce tem em mente para a entrega?";
            });

        autoAtendimentoService.registrarContextoEnsino(acao.getId(), "Seja mais direto ao falar de prazo");

        assertEquals(StatusAcaoPendente.EXECUTADA, status(acao));
        autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");
        verify(scraperService, times(1)).enviarPergunta(anyLong(), anyString());
    }

    @Test
    @DisplayName("Acao aprovada enquanto a IA lia a resposta da duvida continua EXECUTADA")
    void respostaDeDuvidaNaoReabreAcaoAprovada() {
        habilitarEscritaRealMockada();
        AcaoPendente acao = pergunta("Oi, voce consegue confirmar o prazo ideal?");
        when(avaliadorIaService.reescreverRascunhoComOrientacao(anyString(), anyString(), anyString()))
            .thenAnswer(invocacao -> {
                autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");
                return "Oi, qual prazo voce tem em mente para a entrega?";
            });

        autoAtendimentoService.responderDuvidaIa(acao.getId(), "Pergunte so o prazo", "Perguntar uma coisa por vez");

        assertEquals(StatusAcaoPendente.EXECUTADA, status(acao));
        autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");
        verify(scraperService, times(1)).enviarPergunta(anyLong(), anyString());
    }

    @Test
    @DisplayName("Acao devolvida para a fila fica PENDENTE no banco mesmo com a sessao aberta do painel")
    void acaoDevolvidaFicaPendenteComSessaoAberta() {
        AcaoPendente acao = pergunta("Oi, voce consegue confirmar o prazo ideal?");
        EntityManager sessaoDaRequisicao = entityManagerFactory.createEntityManager();
        TransactionSynchronizationManager.bindResource(
            entityManagerFactory, new EntityManagerHolder(sessaoDaRequisicao));
        try {
            autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");
        } finally {
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            sessaoDaRequisicao.close();
        }

        assertEquals(StatusAcaoPendente.PENDENTE, status(acao));
    }

    @Test
    @DisplayName("Envio sem confirmacao da plataforma encerra a acao e pede para conferir a conversa")
    void envioSemConfirmacaoNaoVoltaParaAFila() {
        habilitarEscritaRealMockada();
        AcaoPendente acao = pergunta("Oi, voce consegue confirmar o prazo ideal?");
        when(scraperService.enviarPergunta(anyLong(), anyString())).thenThrow(new MarketplaceAdapterException(
            PlataformaFreela.FREELAS_99,
            MarketplaceAdapterErrorType.ENVIO_INCERTO,
            "99Freelas nao respondeu depois do envio: Read timed out"
        ));

        String retorno = autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");
        autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");

        assertTrue(retorno.contains("não confirmou o envio"), retorno);
        assertTrue(retorno.contains("Confira a conversa"), retorno);
        assertEquals(StatusAcaoPendente.ERRO, status(acao));
        verify(scraperService, times(1)).enviarPergunta(anyLong(), anyString());
    }

    @Test
    @DisplayName("Texto com palavra tecnica aprovado pelo operador e enviado")
    void textoTecnicoAprovadoPeloOperadorEEnviado() {
        habilitarEscritaRealMockada();
        AcaoPendente acao = pergunta("Consigo fazer esse sistema em Java, com teste e validacao dos dados.");

        autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");

        assertEquals(StatusAcaoPendente.EXECUTADA, status(acao));
        verify(scraperService, times(1)).enviarPergunta(anyLong(), anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Oi, me chama no whatsapp 11 98888-7777 que a gente fecha por fora.",
        "Oi, qual o prazo? Qual o orcamento? Qual a tecnologia?"
    })
    @DisplayName("Aprovacao do operador nao libera contato externo nem excesso de perguntas")
    void aprovacaoNaoLiberaBloqueioDuro(String mensagem) {
        habilitarEscritaRealMockada();
        AcaoPendente acao = pergunta(mensagem);

        autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");

        verify(scraperService, never()).enviarPergunta(anyLong(), anyString());
        assertNotEquals(StatusAcaoPendente.EXECUTADA, status(acao));
    }

    @Test
    @DisplayName("Resposta que falhou no envio nao impede o card da mensagem seguinte do cliente")
    void envioComErroNaoBloqueiaAConversa() {
        habilitarEscritaRealMockada();
        when(scraperService.listarConversasInbox()).thenReturn(List.of(ConversaResumo.builder()
            .idConversa(7701L).idProjeto(8801L).nomeProjeto("Site institucional").nomeCliente("Cliente")
            .idCliente(1L).idFreelancer(2L).build()));
        MensagemConversa primeira = doCliente(9001L, "Consegue fazer?", 1000L);
        when(scraperService.listarMensagensConversa(7701L)).thenReturn(List.of(primeira));
        when(scraperService.enviarMensagemConversa(anyLong(), anyString())).thenThrow(new MarketplaceAdapterException(
            PlataformaFreela.FREELAS_99, MarketplaceAdapterErrorType.FALHA_ENVIO, "99Freelas recusou a mensagem"));
        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);
        AcaoPendente acao = pendentes().get(0);

        autoAtendimentoService.processarFeedback(acao.getId(), true, "BOM_TOM");

        assertEquals(StatusAcaoPendente.ERRO, status(acao));
        assertEquals(0, mensagemClienteRegistroRepository.countByStatus(StatusMensagemCliente.PENDENTE));

        when(scraperService.listarMensagensConversa(7701L))
            .thenReturn(List.of(primeira, doCliente(9002L, "Oi, ainda por ai?", 2000L)));
        when(avaliadorIaService.sugerirRespostaConversa(any(Projeto.class), anyString(), anyString()))
            .thenReturn("Oi, estou por aqui sim. Consigo seguir com voce pela plataforma.");
        autoAtendimentoService.sincronizarInbox(ModoSistema.REGULAR);

        assertEquals(1, pendentes().size(), "A segunda mensagem do cliente precisa gerar card");
        assertTrue(pendentes().get(0).getPayloadJson().contains("estou por aqui sim"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void edicaoManualDuranteIaPrevalece(boolean ensino) {
        AcaoPendente acao = pergunta("Oi, voce consegue confirmar o prazo ideal?");
        when(avaliadorIaService.reescreverRascunhoComOrientacao(anyString(), anyString(), anyString()))
            .thenAnswer(invocacao -> {
                String lido = acaoPendenteRepository.buscarPayload(acao.getId());
                assertEquals(1, acaoPendenteRepository.atualizarRascunhoPendente(lido, acao.getId(),
                    lido.replace("prazo ideal", "prazo manual"), "manual", LocalDateTime.now()));
                return "Oi, qual prazo voce tem em mente para a entrega?";
            });
        if (ensino) autoAtendimentoService.registrarContextoEnsino(acao.getId(), "Pergunte so o prazo");
        else autoAtendimentoService.responderDuvidaIa(acao.getId(), "Pergunte so o prazo", "Uma pergunta");
        assertTrue(acaoPendenteRepository.buscarPayload(acao.getId()).contains("prazo manual"));
    }

    @Test
    void rascunhoVazioERegistroTelegramNaoSobrescrevemReescrita() {
        AcaoPendente acao = pergunta("");
        String vazio = acao.getPayloadJson();
        LocalDateTime agora = LocalDateTime.now();
        assertEquals(1, acaoPendenteRepository.atualizarRascunhoPendente(vazio, acao.getId(), "novo", "manual", agora));
        assertEquals(0, acaoPendenteRepository.atualizarRascunhoPendente(vazio, acao.getId(), vazio, "bloqueada", agora));
        assertEquals(0, acaoPendenteRepository.registrarTelegram(acao.getId(), vazio, "antigo", agora));
        assertEquals("novo", acaoPendenteRepository.buscarPayload(acao.getId()));
    }

    @Test
    void devolucaoAntigaNaoDesfazNovaAprovacao() {
        Long id = pergunta("Oi, qual o prazo?").getId();
        LocalDateTime primeira = LocalDateTime.now().withNano(0);
        var pendente = StatusAcaoPendente.PENDENTE;
        var aprovada = StatusAcaoPendente.APROVADA;
        assertEquals(1, acaoPendenteRepository.transicaoAtomicaDeStatus(id, pendente, aprovada, primeira));
        assertEquals(1, acaoPendenteRepository.devolverAprovada(id, primeira, "motivo", primeira.plusSeconds(1)));
        assertEquals(1, acaoPendenteRepository.transicaoAtomicaDeStatus(id, pendente, aprovada, primeira.plusSeconds(2)));
        assertEquals(0, acaoPendenteRepository.devolverAprovada(id, primeira, "atrasada", primeira.plusSeconds(3)));
        assertEquals(aprovada, acaoPendenteRepository.buscarStatus(id));
        assertEquals("motivo", acaoPendenteRepository.findById(id).orElseThrow().getObservacaoUsuario());
    }

    private AcaoPendente pergunta(String mensagem) {
        return acaoEnsino(TipoAcaoPendente.ENVIAR_PERGUNTA, StatusAcaoPendente.PENDENTE, "Site institucional", mensagem);
    }

    private StatusAcaoPendente status(AcaoPendente acao) {
        return acaoPendenteRepository.findById(acao.getId()).orElseThrow().getStatus();
    }

    private List<AcaoPendente> pendentes() {
        return acaoPendenteRepository.findByStatusOrderByDataCriacaoDesc(StatusAcaoPendente.PENDENTE);
    }

    private static MensagemConversa doCliente(Long id, String texto, long quando) {
        return MensagemConversa.builder().id(id).idConversa(7701L).texto(texto)
            .dataCriacaoMillis(quando).enviadaPorMim(false).build();
    }
}
