package com.freelasatende.service.impl;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.freelasatende.model.dto.ConversaResumo;
import com.freelasatende.model.dto.MensagemConversa;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.InteracaoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * O aviso de contato liberado chega como mensagem de sistema, que o fluxo de
 * resposta descarta. Estes testes fixam que ele vira alerta, uma unica vez.
 */
class ContatoLiberadoNotificadorTest {

    private static final String AVISO = "O empregador nao respondeu ao seu interesse. Portanto "
        + "divulgamos agora os dados de contato do empregador. Se desejar, voce pode conta-los "
        + "diretamente: Nome do cliente: Pedro Henrique E-mail: pedro@empresa.com "
        + "Telefone: (11) 98765-4321";

    private InteracaoRepository interacaoRepository;
    private AutoAtendimentoConversaHandler.Hooks hooks;
    private ConversaResumo conversa;
    private Projeto projeto;
    private ControleReenvioAlerta controleReenvio;

    @BeforeEach
    void setup() {
        controleReenvio = new ControleReenvioAlerta();
        interacaoRepository = mock(InteracaoRepository.class);
        hooks = mock(AutoAtendimentoConversaHandler.Hooks.class);
        when(hooks.alertarContatoLiberado(any())).thenReturn(true);
        conversa =ConversaResumo.builder()
            .plataforma(PlataformaFreela.FREELANCER_BR)
            .idConversa(77L)
            .nomeProjeto("Banco de Dados")
            .nomeCliente("Pedro Henrique")
            .build();
        projeto = Projeto.builder()
            .id(12L)
            .plataforma(PlataformaFreela.FREELANCER_BR)
            .titulo("Banco de Dados")
            .build();
    }

    private MensagemConversa mensagem(long id, String texto, boolean sistema, boolean minha) {
        return MensagemConversa.builder()
            .plataforma(PlataformaFreela.FREELANCER_BR)
            .id(id)
            .idConversa(77L)
            .texto(texto)
            .sistema(sistema)
            .enviadaPorMim(minha)
            .excluida(false)
            .build();
    }

    @Test
    @DisplayName("mensagem de sistema com contato liberado vira alerta no Telegram")
    void avisaContatoLiberado() {
        when(interacaoRepository.existsByTipoAndConteudo(any(), anyString())).thenReturn(false);

        int alertados = ContatoLiberadoNotificador.notificar(
            conversa, projeto, List.of(mensagem(5L, AVISO, true, false)),
            ModoSistema.LIVRE, interacaoRepository, hooks, controleReenvio);

        assertEquals(1, alertados);
        ArgumentCaptor<String> alerta = ArgumentCaptor.forClass(String.class);
        verify(hooks).alertarContatoLiberado(alerta.capture());
        assertTrue(alerta.getValue().contains("Consegui os contatos do cliente"));
        assertTrue(alerta.getValue().contains("pedro@empresa.com"));
        assertTrue(alerta.getValue().contains("(11) 98765-4321"));
        assertTrue(alerta.getValue().contains("Banco de Dados"));
        verify(hooks).registrarInteracao(
            eq(PlataformaFreela.FREELANCER_BR), eq(12L), anyString(),
            eq(TipoInteracao.MENSAGEM_RECEBIDA), anyString(), eq(ModoSistema.LIVRE));
    }

    @Test
    @DisplayName("nao repete alerta de mensagem ja registrada")
    void naoRepeteAlerta() {
        when(interacaoRepository.existsByTipoAndConteudo(any(), anyString())).thenReturn(true);

        int alertados = ContatoLiberadoNotificador.notificar(
            conversa, projeto, List.of(mensagem(5L, AVISO, true, false)),
            ModoSistema.LIVRE, interacaoRepository, hooks, controleReenvio);

        assertEquals(0, alertados);
        verify(hooks, never()).alertarContatoLiberado(anyString());
    }

    @Test
    @DisplayName("conversa comum nao gera alerta")
    void conversaComumNaoAlerta() {
        when(interacaoRepository.existsByTipoAndConteudo(any(), anyString())).thenReturn(false);

        int alertados = ContatoLiberadoNotificador.notificar(
            conversa, projeto,
            List.of(mensagem(6L, "Ola, ainda esta em aberto?", false, false),
                    mensagem(7L, "Obrigado pelo contato.", false, true)),
            ModoSistema.LIVRE, interacaoRepository, hooks, controleReenvio);

        assertEquals(0, alertados);
        verify(hooks, never()).alertarContatoLiberado(anyString());
    }

    @Test
    @DisplayName("alerta em espera nao registra nem alerta, mas outra mensagem da lista e enviada")
    void alertaEmEsperaNaoBloqueiaOutraMensagem() {
        long[] relogio = {0L};
        ControleReenvioAlerta controle = new ControleReenvioAlerta(() -> relogio[0]);
        when(interacaoRepository.existsByTipoAndConteudo(any(), anyString())).thenReturn(false);
        when(hooks.alertarContatoLiberado(anyString())).thenReturn(false, false, true);
        MensagemConversa pendente = mensagem(5L, AVISO, true, false);
        MensagemConversa outra = mensagem(6L, AVISO, true, false);

        ContatoLiberadoNotificador.notificar(
            conversa, projeto, List.of(pendente), ModoSistema.LIVRE, interacaoRepository, hooks, controle);
        ContatoLiberadoNotificador.notificar(
            conversa, projeto, List.of(pendente), ModoSistema.LIVRE, interacaoRepository, hooks, controle);
        relogio[0] = 30_000_000_000L;
        int alertados = ContatoLiberadoNotificador.notificar(
            conversa, projeto, List.of(pendente, outra), ModoSistema.LIVRE, interacaoRepository, hooks, controle);

        assertEquals(1, alertados);
        verify(hooks, times(3)).registrarInteracao(
            eq(PlataformaFreela.FREELANCER_BR), eq(12L), anyString(),
            eq(TipoInteracao.MENSAGEM_RECEBIDA), anyString(), eq(ModoSistema.LIVRE));
        verify(hooks, times(3)).alertarContatoLiberado(anyString());
    }

    @Test
    @DisplayName("mesmo apos pausa longa, a 15a falha preserva o registro e gera um unico erro sem dados do cliente")
    void desisteNaDecimaQuintaFalha() {
        long[] relogio = {0L};
        ControleReenvioAlerta controle = new ControleReenvioAlerta(() -> relogio[0]);
        when(interacaoRepository.existsByTipoAndConteudo(any(), anyString())).thenReturn(false);
        when(hooks.alertarContatoLiberado(anyString())).thenReturn(false);
        MensagemConversa pendente = mensagem(5L, AVISO, true, false);

        Logger logger = (Logger) LoggerFactory.getLogger(ContatoLiberadoNotificador.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            for (int tentativa = 1; tentativa <= 14; tentativa++) {
                ContatoLiberadoNotificador.notificar(
                    conversa, projeto, List.of(pendente), ModoSistema.LIVRE, interacaoRepository, hooks, controle);
                relogio[0] += Duration.ofHours(5).toNanos();
            }
            assertThat(logs.list).noneMatch(evento -> evento.getLevel() == Level.ERROR);
            relogio[0] += Duration.ofHours(24).toNanos();
            ContatoLiberadoNotificador.notificar(
                conversa, projeto, List.of(pendente), ModoSistema.LIVRE, interacaoRepository, hooks, controle);
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }

        assertThat(logs.list).filteredOn(evento -> evento.getLevel() == Level.ERROR)
            .extracting(ILoggingEvent::getFormattedMessage)
            .containsExactly("[FREELANCER_BR][CONTATO] alerta da conversa 77 desistiu apos 15 tentativas sem confirmacao do Telegram");
        assertThat(logs.list).allSatisfy(evento -> assertThat(evento.getFormattedMessage())
            .doesNotContain("Pedro Henrique", "pedro@empresa.com", "(11) 98765-4321"));

        verify(hooks, times(15)).registrarInteracao(
            eq(PlataformaFreela.FREELANCER_BR), eq(12L), anyString(),
            eq(TipoInteracao.MENSAGEM_RECEBIDA), anyString(), eq(ModoSistema.LIVRE));
        verify(interacaoRepository, times(14))
            .deleteByTipoAndConteudo(eq(TipoInteracao.MENSAGEM_RECEBIDA), anyString());
        verify(hooks, times(15)).alertarContatoLiberado(anyString());
    }

    @Test
    @DisplayName("apos desistir um controle novo nao alerta porque o registro persiste")
    void registroPersistidoImpedeControleNovoDeAlertar() {
        when(interacaoRepository.existsByTipoAndConteudo(any(), anyString())).thenReturn(true);

        int alertados = ContatoLiberadoNotificador.notificar(
            conversa, projeto, List.of(mensagem(5L, AVISO, true, false)),
            ModoSistema.LIVRE, interacaoRepository, hooks, new ControleReenvioAlerta());

        assertEquals(0, alertados);
        verify(hooks, never()).alertarContatoLiberado(anyString());
        verify(hooks, never()).registrarInteracao(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("a chave de idempotencia distingue plataforma, conversa e mensagem")
    void chaveEhEstavel() {
        String a = ContatoLiberadoNotificador.chave(PlataformaFreela.FREELANCER_BR, 77L, 5L);
        assertEquals("contato-liberado|plataforma:" + PlataformaFreela.FREELANCER_BR.key() + "|conversa:77|mensagem:5", a);
        assertTrue(!a.equals(ContatoLiberadoNotificador.chave(PlataformaFreela.FREELANCER, 77L, 5L)));
    }
}

