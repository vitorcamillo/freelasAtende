package com.freelasatende.service.impl;

import com.freelasatende.model.dto.ConversaResumo;
import com.freelasatende.model.dto.MensagemConversa;
import com.freelasatende.model.entity.Aprendizado;
import com.freelasatende.model.enums.StatusMensagemCliente;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.AprendizadoRepository;
import com.freelasatende.repository.MensagemClienteRegistroRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AprendizadoConversaServiceTest {
    private final AprendizadoRepository repo = mock(AprendizadoRepository.class);
    private final MensagemClienteRegistroRepository registros = mock(MensagemClienteRegistroRepository.class);
    private final AcaoPendenteRepository acoes = mock(AcaoPendenteRepository.class);
    private final AprendizadoConversaService service = new AprendizadoConversaService(repo, registros, acoes);
    private final ConversaResumo conversa = ConversaResumo.builder().idConversa(3L).idProjeto(7L).nomeCliente("Lia").build();
    private final MensagemConversa minha = MensagemConversa.builder().id(1L).dataCriacaoMillis(1_800_000_000_000L).enviadaPorMim(true)
        .texto("Lia posso ajustar os campos do cadastro").build();

    @BeforeEach
    void registrosAntigos() {
        when(registros.buscarInicioDosRegistros(any())).thenReturn(LocalDateTime.of(1960, 1, 1, 0, 0));
    }

    @Test
    void adiaAprendizadoDuranteEnvioERetomaDepois() {
        when(acoes.existsByPlataformaAndConversaIdAndStatusAndDataAtualizacaoGreaterThanEqual(
            any(), eq(3L), eq(com.freelasatende.model.enums.StatusAcaoPendente.APROVADA), any()))
            .thenReturn(true, false);
        service.aprender(conversa, List.of(minha));
        verifyNoInteractions(repo, registros);
        service.aprender(conversa, List.of(minha));
        verify(repo).save(any());
    }

    @Test
    void mensagemAnteriorAosRegistrosNaoEAprendida() {
        when(registros.buscarInicioDosRegistros(any())).thenReturn(LocalDateTime.of(2090, 1, 1, 0, 0), (LocalDateTime) null);
        service.aprender(conversa, List.of(minha));
        service.aprender(conversa, List.of(minha));
        verify(repo, never()).save(any());
    }

    @Test
    void envioSemConfirmacaoNaoViraPalavraDoDono() {
        // Incerto encerra a acao em ERRO e descarta o rascunho, mas a mensagem pode ter chegado ao cliente.
        for (var status : StatusMensagemCliente.values()) {
            clearInvocations(repo);
            registrarPreview(status, minha.getTexto());
            service.aprender(conversa, List.of(minha));
            verify(repo, times("BLOQUEADA".equals(status.name()) ? 1 : 0)).save(any());
        }
    }

    private void registrarPreview(StatusMensagemCliente status, String texto) {
        doAnswer(i -> i.<java.util.Collection<?>>getArgument(3).contains(status) ? List.of(texto) : List.of())
            .when(registros).buscarPreviews(any(), any(), any(), any());
    }

    @Test
    void rascunhoSoExcluiTextoIgualAposNormalizacao() {
        String base = "Consigo revisar o cadastro e a integracao de estoque. ".repeat(4);
        for (var status : List.of(StatusMensagemCliente.SIMULADA, StatusMensagemCliente.PENDENTE, StatusMensagemCliente.DESCARTADA)) {
            clearInvocations(repo);
            registrarPreview(status, base + "Hoje");
            minha.setTexto(base + "hoje!");
            service.aprender(conversa, List.of(minha));
            verify(repo, never()).save(any());
            minha.setTexto("Boa tarde! " + base + "Hoje");
            service.aprender(conversa, List.of(minha));
            minha.setTexto(base + "Amanha");
            service.aprender(conversa, List.of(minha));
            verify(repo, times(2)).save(any());
        }
    }

    @Test
    void rascunhoNaoConfirmaAberturaParaMensagensSemDataOuAnterioresAosRegistros() {
        when(registros.buscarInicioDosRegistros(any())).thenReturn(LocalDateTime.of(2090, 1, 1, 0, 0));
        var abertura = MensagemConversa.builder().id(2L).enviadaPorMim(true).texto("Qual sistema voce usa hoje na loja?").build();
        var semData = MensagemConversa.builder().id(3L).enviadaPorMim(true).texto("Consigo migrar essa planilha rapidinho").build();
        for (var status : List.of(StatusMensagemCliente.SIMULADA, StatusMensagemCliente.PENDENTE, StatusMensagemCliente.DESCARTADA)) {
            registrarPreview(status, abertura.getTexto());
            service.aprender(conversa, List.of(abertura, semData, minha));
        }
        verify(repo, never()).save(any());
    }

    @Test
    void percorreTodoHistoricoEmLotes() {
        var mensagens = java.util.stream.LongStream.rangeClosed(1, 125)
            .mapToObj(id -> MensagemConversa.builder().id(id).enviadaPorMim(true)
                .dataCriacaoMillis(1_800_000_000_000L + id).texto(minha.getTexto()).build()).toList();
        service.aprender(conversa, mensagens);
        verify(repo, times(3)).buscarChavesExistentes(argThat(c -> c.size() <= 60));
        verify(repo, times(125)).save(any());
    }

    @Test
    void registraUmaVez() {
        when(repo.buscarChavesExistentes(any())).thenReturn(Set.of())
            .thenAnswer(i -> Set.copyOf(i.<java.util.Collection<String>>getArgument(0)));
        service.aprender(conversa, List.of(minha));
        service.aprender(conversa, List.of(minha));
        var captor = ArgumentCaptor.forClass(Aprendizado.class);
        verify(repo).save(captor.capture());
        assertEquals("MENSAGEM_PROPRIA", captor.getValue().getOrigemFeedback());
        assertTrue(captor.getValue().getTextoReescrito().startsWith("[cliente]"));
    }

    @Test
    void botSoEntraSeAbordagemRespondida() {
        when(registros.buscarPreviews(any(), any(), any(), any())).thenReturn(List.of(minha.getTexto()));
        service.aprender(conversa, List.of(minha));
        verify(repo, never()).save(any());
        var resposta = MensagemConversa.builder().id(2L).dataCriacaoMillis(1_800_000_001_000L).enviadaPorMim(false).texto("Pode ajustar").build();
        service.aprender(conversa, List.of(resposta, minha));
        verify(repo).save(argThat(a -> "ABORDAGEM_RESPONDIDA".equals(a.getOrigemFeedback())));
    }

    private int aprendidasComRegistro(String registro, String enviada) {
        clearInvocations(repo);
        when(registros.buscarPreviews(any(), any(), any(), any())).thenReturn(List.of(registro));
        minha.setTexto(enviada);
        service.aprender(conversa, List.of(minha));
        return (int) mockingDetails(repo).getInvocations().stream()
            .filter(i -> i.getMethod().getName().equals("save")).count();
    }

    @Test
    void reconheceTextoDoBotCortadoOuComComplemento() {
        String longo = "Consigo revisar o cadastro e a integracao de estoque. ".repeat(30).strip();
        assertEquals(0, aprendidasComRegistro(longo.substring(0, 500) + "...", longo.substring(0, 800)));
        String medio = "Consigo revisar o cadastro e a integracao de estoque";
        assertEquals(0, aprendidasComRegistro(medio, "Boa tarde! " + medio + ", pode ser?"));
        assertEquals(1, aprendidasComRegistro("Consigo revisar", medio));
        assertEquals(1, aprendidasComRegistro("Qual o prazo que voce imagina para essa entrega?", medio));
    }

    @Test
    void semDataUsaOrdemDaPaginaEAprendeSoEmConversaAbertaPeloBot() {
        var doBot = MensagemConversa.builder().id(9L).enviadaPorMim(true).texto("Qual sistema voce usa hoje na loja?").build();
        var cliente = MensagemConversa.builder().id(5L).enviadaPorMim(false).texto("Uso planilha").build();
        var dono = MensagemConversa.builder().id(2L).enviadaPorMim(true).texto("Consigo migrar essa planilha rapidinho").build();
        service.aprender(conversa, List.of(doBot, cliente, dono));
        verify(repo).save(argThat(a -> "ABORDAGEM_RESPONDIDA".equals(a.getOrigemFeedback())
            && a.getTextoReescrito().contains("Qual sistema")));
        verify(repo, never()).save(argThat(a -> "MENSAGEM_PROPRIA".equals(a.getOrigemFeedback())));

        when(registros.buscarPreviews(any(), any(), any(), any())).thenReturn(List.of(doBot.getTexto()));
        service.aprender(conversa, List.of(doBot, cliente, dono));
        verify(repo).save(argThat(a -> "MENSAGEM_PROPRIA".equals(a.getOrigemFeedback())
            && a.getTextoReescrito().contains("migrar")));
    }

    @Test
    void dataZeroNaoReordenaNemVira1970() {
        var doBot = MensagemConversa.builder().id(9L).dataCriacaoMillis(1_800_000_000_000L).enviadaPorMim(true)
            .texto("Qual sistema voce usa hoje na loja?").build();
        var cliente = MensagemConversa.builder().id(5L).dataCriacaoMillis(0L).enviadaPorMim(false).texto("Uso planilha").build();
        var dono = MensagemConversa.builder().id(2L).dataCriacaoMillis(0L).enviadaPorMim(true)
            .texto("Consigo migrar essa planilha rapidinho").build();
        when(registros.buscarPreviews(any(), any(), any(), any())).thenReturn(List.of(doBot.getTexto()));
        service.aprender(conversa, List.of(doBot, cliente, dono));
        verify(repo).save(argThat(a -> "ABORDAGEM_RESPONDIDA".equals(a.getOrigemFeedback())
            && a.getTextoReescrito().contains("Qual sistema")));
        verify(repo).save(argThat(a -> "MENSAGEM_PROPRIA".equals(a.getOrigemFeedback()) && a.getData().getYear() > 2020));
    }

    @Test
    void idSequencialOrdenaEAberturaDoClienteNaoLiberaAprendizado() {
        var cliente = MensagemConversa.builder().id(1L).dataCriacaoMillis(1L).enviadaPorMim(false)
            .texto("Qual sistema voce usa hoje na loja?").build();
        var dono = MensagemConversa.builder().id(2L).dataCriacaoMillis(2L).enviadaPorMim(true)
            .texto("Consigo migrar essa planilha rapidinho").build();
        when(registros.buscarPreviews(any(), any(), any(), any())).thenReturn(List.of(cliente.getTexto()));
        service.aprender(conversa, List.of(dono, cliente));
        verify(repo, never()).save(any());
    }

    @Test
    void falhaNaoInterrompeAtendimento() {
        when(registros.buscarPreviews(any(), any(), any(), any())).thenThrow(new IllegalStateException());
        var fachada = new AprendizadoServiceImpl(repo, new com.fasterxml.jackson.databind.ObjectMapper());
        ReflectionTestUtils.setField(fachada, "aprendizadoConversa", service);
        assertDoesNotThrow(() -> fachada.aprenderConversa(conversa, List.of(minha)));
        verify(registros).buscarPreviews(any(), any(), any(), any());
    }
}
