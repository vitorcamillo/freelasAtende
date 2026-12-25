package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.dto.ConversaResumo;
import com.freelasatende.model.dto.MensagemConversa;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Interacao;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.repository.ProjetoRepository;
import com.freelasatende.service.interfaceServico.AvaliadorIaService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DataJpaTest
@ActiveProfiles("test")
class DeduplicacaoMensagemRecebidaTest {

    private static final String AVISO = "Portanto divulgamos agora os dados de contato do empregador. "
        + "Nome do cliente: Cliente Teste E-mail: cliente@example.com Telefone: (11) 90000-0000";

    @Autowired
    private InteracaoRepository interacaoRepository;

    private MarketplaceAdapter adapter;
    private AvaliadorIaService avaliadorIaService;
    private AcaoPendenteRepository acaoPendenteRepository;
    private ProjetoRepository projetoRepository;
    private AutoAtendimentoConversaHandler.Hooks hooks;
    private AcaoPendente pendente;
    private ControleReenvioAlerta controleReenvio;

    @BeforeEach
    void setUp() {
        controleReenvio = new ControleReenvioAlerta();
        adapter = mock(MarketplaceAdapter.class);
        avaliadorIaService = mock(AvaliadorIaService.class);
        acaoPendenteRepository = RepositorioDeAcoesMock.semDisputa();
        projetoRepository = mock(ProjetoRepository.class);
        hooks = mock(AutoAtendimentoConversaHandler.Hooks.class);
        pendente = AcaoPendente.builder()
            .tipo(TipoAcaoPendente.RESPONDER_CONVERSA)
            .status(StatusAcaoPendente.PENDENTE)
            .build();

        when(avaliadorIaService.sugerirRespostaConversa(any(Projeto.class), anyString(), anyString()))
            .thenReturn("Sim, consigo seguir por aqui.");
        when(acaoPendenteRepository.findFirstByPlataformaAndConversaIdAndTipoAndStatusOrderByDataCriacaoDesc(
            any(),
            any(),
            any(),
            any()
        )).thenReturn(Optional.empty());
        when(hooks.criarOuRecuperarAcaoConversa(any(), anyString(), anyString(), anyString(), any()))
            .thenReturn(pendente);
        doAnswer(invocation -> {
            new HistoricoServiceImpl(interacaoRepository).registrarInteracao(Interacao.builder()
                .plataforma(invocation.getArgument(0))
                .projetoId(invocation.getArgument(1))
                .projetoTitulo(invocation.getArgument(2))
                .tipo(invocation.getArgument(3))
                .conteudo(invocation.getArgument(4))
                .modoUsado(invocation.getArgument(5))
                .build());
            return null;
        }).when(hooks).registrarInteracao(any(), any(), any(), any(), any(), any());
        when(hooks.alertarContatoLiberado(anyString())).thenReturn(true);
    }

    @Test
    @DisplayName("Alerta de contato que falhou e tentado de novo e para depois de confirmado")
    void alertaNaoConfirmadoETentadoDeNovoSemDuplicar() throws Exception {
        when(hooks.alertarContatoLiberado(anyString())).thenReturn(false, true);
        MensagemConversa mensagem = mensagem(12L, AVISO);

        rodar(PlataformaFreela.WORKANA, mensagem);
        rodar(PlataformaFreela.WORKANA, mensagem);
        rodar(PlataformaFreela.WORKANA, mensagem);

        alertas(2);
        rascunhos(1);
    }

    @Test
    void omiteContatosDaMensagemEHistoricoParaIaMasPreservaAlerta() throws Exception {
        MensagemConversa anterior = mensagem(10L, "Contact details of the employer:\nName: Alice Example");
        anterior.setDataCriacaoMillis(800L);
        MensagemConversa pergunta = mensagem(11L, "Qual o prazo?");
        pergunta.setDataCriacaoMillis(900L);

        rodar(PlataformaFreela.WORKANA, anterior, pergunta, mensagem(12L, AVISO));

        verify(avaliadorIaService).sugerirRespostaConversa(any(Projeto.class),
            argThat(h -> h.contains("Qual o prazo?") && !h.contains("Alice Example")
                && !h.contains("Cliente Teste") && !h.contains("cliente@example.com")
                && !h.contains("90000-0000")),
            eq("[Contato liberado pela plataforma. Dados omitidos.]"));
        verify(hooks).alertarContatoLiberado(contains("cliente@example.com"));

        var json = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(hooks).criarOuRecuperarAcaoConversa(any(), anyString(), json.capture(), anyString(), any());
        var payload = new ObjectMapper().readTree(json.getValue());
        assertFalse(payload.path("historicoConversa").asText().contains("Alice Example"));
        assertTrue(payload.path("mensagemGatilhoTexto").asText().contains("cliente@example.com"));
        String contexto = ContextoAcaoIaFormatter.montar(pendente, payload, "Reescreva");
        assertTrue(contexto.contains("Qual o prazo?"));
        for (String dado : List.of("Alice Example", "Cliente Teste", "cliente@example.com", "90000-0000")) {
            assertFalse(contexto.contains(dado));
        }
    }

    @Test
    @DisplayName("Card antigo com contato em claro nao leva o contato para a reescrita da IA")
    void cardAntigoNaoVazaContatoNaReescrita() {
        var payload = new ObjectMapper().createObjectNode()
            .put("historicoConversa", "Cliente: " + AVISO + "\n")
            .put("mensagemGatilhoTexto", AVISO);
        payload.putArray("duvidas").add("Como responder: \"" + AVISO.substring(0, 87) + "...\"?");

        pendente.setObservacaoUsuario("Duvida IA: " + AVISO.substring(0, 87) + "... | Resposta: ok");

        String contexto = ContextoAcaoIaFormatter.montar(pendente, payload, "Reescreva");

        assertTrue(contexto.contains("Dados omitidos"));
        for (String dado : List.of("Nome do cliente: C", "cliente@example.com", "90000-0000")) {
            assertFalse(contexto.contains(dado));
        }
    }

    @Test
    @DisplayName("Historico de conversa longa nao e gravado em dobro no payload")
    void payloadNaoDuplicaHistoricoDeConversaLonga() throws Exception {
        MensagemConversa[] longas = java.util.stream.LongStream.rangeClosed(1, 40)
            .mapToObj(id -> mensagem(id, "x".repeat(900)))
            .toArray(MensagemConversa[]::new);

        rodar(PlataformaFreela.WORKANA, longas);

        var json = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(hooks).criarOuRecuperarAcaoConversa(any(), anyString(), json.capture(), anyString(), any());
        assertTrue(json.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 65_535);
    }

    @Test
    void ensinoOmiteContatoAntesDeResumirMensagem() {
        var aviso = mensagem(12L, AVISO);
        var conversa = ConversaResumo.builder().nomeProjeto("Projeto").build();
        assertTrue(ConversaPayloadFormatter.perguntaEnsinoConversa(aviso, conversa).contains("Dados omitidos"));
        assertTrue(ConversaPayloadFormatter.duvidasInternasConversa(aviso).get(0).contains("Dados omitidos"));
    }

    @Test
    @DisplayName("Resposta a duvida de card antigo nao leva o contato da pergunta para a IA")
    void respostaDeDuvidaDeCardAntigoOmiteContato() {
        var payload = new ObjectMapper().createObjectNode()
            .put("mensagem", "Rascunho atual")
            .put("mensagemGatilhoTexto", AVISO)
            .put("perguntaParaUsuario", "Como responder: " + AVISO + "?");
        pendente.setPayloadJson(payload.toString());
        when(acaoPendenteRepository.findById(1L)).thenReturn(Optional.of(pendente));

        new AutoAtendimentoFeedbackHandler(acaoPendenteRepository, new ObjectMapper(), avaliadorIaService, null, null,
            mock(AutoAtendimentoAprendizadoHelper.class), mock(AutoAtendimentoFeedbackHandler.Hooks.class), false, true)
            .responderDuvidaIa(1L, "Pode responder", "");

        verify(avaliadorIaService).reescreverRascunhoComOrientacao(
            argThat(contexto -> !contexto.contains("cliente@example.com")), eq("Rascunho atual"),
            argThat(orientacao -> !orientacao.contains("cliente@example.com") && orientacao.contains("Pode responder")));
    }

    @Test
    @DisplayName("Contato liberado em mensagem comum alerta e cria rascunho uma unica vez")
    void contatoLiberadoEmMensagemComumNaoRepeteAlertaNemRascunho() throws Exception {
        MensagemConversa mensagem = mensagem(12L, AVISO);

        rodar(PlataformaFreela.WORKANA, mensagem);
        rodar(PlataformaFreela.WORKANA, mensagem);

        alertas(1);
        rascunhos(1);
    }

    @Test
    @DisplayName("Mensagem 123 ja tratada nao esconde a mensagem 12")
    void mensagem123JaTratadaNaoEscondeMensagem12() throws Exception {
        gravar("plataforma:WORKANA|conversa:77|mensagem:123 | texto antigo");

        rodar(PlataformaFreela.WORKANA, mensagem(12L, "Ainda precisa fazer?"));

        rascunhos(1);
    }

    @Test
    @DisplayName("Contato da mensagem 123 ja avisado nao esconde o contato da mensagem 12")
    void contatoDa123JaAvisadoNaoEscondeContatoDa12() throws Exception {
        gravar("Contato do cliente liberado pela plataforma. "
            + "contato-liberado|plataforma:WORKANA|conversa:77|mensagem:123");

        rodar(PlataformaFreela.WORKANA, mensagem(12L, AVISO));

        alertas(1);
    }

    @ParameterizedTest
    @EnumSource(PlataformaFreela.class)
    @DisplayName("Registro antigo normal continua suprimindo o rascunho da mesma mensagem")
    void registroAntigoNormalSuprimeRascunho(PlataformaFreela plataforma) throws Exception {
        gravar("plataforma:" + plataforma.key() + "|conversa:77|mensagem:12 | Ainda precisa fazer?");

        rodar(plataforma, mensagem(12L, "Ainda precisa fazer?"));

        rascunhos(0);
    }

    @ParameterizedTest
    @EnumSource(PlataformaFreela.class)
    @DisplayName("Registro antigo ignorado por escopo continua suprimindo o rascunho da mesma mensagem")
    void registroAntigoIgnoradoPorEscopoSuprimeRascunho(PlataformaFreela plataforma) throws Exception {
        gravar("plataforma:" + plataforma.key() + "|conversa:77|mensagem:12 "
            + "| Ignorado por escopo: fora do foco | Ainda precisa fazer?");

        rodar(plataforma, mensagem(12L, "Ainda precisa fazer?"));

        rascunhos(0);
    }

    @ParameterizedTest
    @EnumSource(PlataformaFreela.class)
    @DisplayName("Contato antigo ja avisado continua suprimindo o alerta da mesma mensagem")
    void contatoAntigoJaAvisadoSuprimeAlerta(PlataformaFreela plataforma) throws Exception {
        gravar("Contato do cliente liberado pela plataforma. "
            + "contato-liberado|plataforma:" + plataforma.key()
            + "|conversa:77|mensagem:12");

        rodar(plataforma, mensagem(12L, AVISO));

        alertas(0);
    }

    @Test
    @DisplayName("Sublinhado na chave da plataforma nao funciona como curinga")
    void sublinhadoNaChaveDaPlataformaNaoEhCuringa() throws Exception {
        gravar("plataforma:FREELANCERXBR|conversa:77|mensagem:12 | texto");

        rodar(PlataformaFreela.FREELANCER_BR, mensagem(12L, "texto"));

        rascunhos(1);
    }

    @Test
    @DisplayName("Texto longo cortado no historico ainda deduplica a mesma mensagem")
    void textoLongoCortadoAindaDeduplicaMesmaMensagem() throws Exception {
        String textoLongo = "x".repeat(6000);
        MensagemConversa mensagem = mensagem(12L, textoLongo);

        rodar(PlataformaFreela.WORKANA, mensagem);
        rodar(PlataformaFreela.WORKANA, mensagem);

        rascunhos(1);
    }

    private void rodar(PlataformaFreela plataforma, MensagemConversa... mensagens) throws Exception {
        when(adapter.plataforma()).thenReturn(plataforma);
        when(adapter.listarMensagensConversa(77L)).thenReturn(List.of(mensagens));

        AutoAtendimentoConversaHandler handler = new AutoAtendimentoConversaHandler(
            new MarketplaceAdapterRegistry(List.of(adapter)),
            avaliadorIaService,
            acaoPendenteRepository,
            interacaoRepository,
            projetoRepository,
            new ObjectMapper(),
            new OperationalSafetyPolicy(),
            hooks,
            controleReenvio,
            true,
            false
        );
        ConversaResumo conversa = ConversaResumo.builder()
            .plataforma(plataforma)
            .idConversa(77L)
            .idProjeto(plataforma.idInterno(123L))
            .nomeProjeto("Projeto Teste")
            .nomeCliente("Cliente Teste")
            .build();

        handler.processarConversa(conversa, ModoSistema.REGULAR);
    }

    private MensagemConversa mensagem(long id, String texto) {
        return MensagemConversa.builder()
            .id(id)
            .idConversa(77L)
            .texto(texto)
            .dataCriacaoMillis(1000L)
            .enviadaPorMim(false)
            .sistema(false)
            .excluida(false)
            .build();
    }

    private void gravar(String conteudo) {
        interacaoRepository.saveAndFlush(Interacao.builder()
            .plataforma(PlataformaFreela.padrao())
            .tipo(TipoInteracao.MENSAGEM_RECEBIDA)
            .conteudo(conteudo)
            .build());
    }

    private void rascunhos(int vezes) {
        verify(hooks, times(vezes)).criarOuRecuperarAcaoConversa(
            any(),
            anyString(),
            anyString(),
            anyString(),
            eq(ModoSistema.REGULAR)
        );
    }

    private void alertas(int vezes) {
        verify(hooks, times(vezes)).alertarContatoLiberado(anyString());
    }
}
