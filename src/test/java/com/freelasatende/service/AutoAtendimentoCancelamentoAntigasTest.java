package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Interacao;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.service.interfaceServico.AprendizadoService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.service.interfaceServico.HistoricoService;
import com.freelasatende.service.interfaceServico.TelegramService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false)
@ActiveProfiles("test")
class AutoAtendimentoCancelamentoAntigasTest {
    @Autowired private InteracaoRepository interacoes;
    @Autowired private AcaoPendenteRepository acoes;
    private final TelegramService telegram = mock(TelegramService.class);
    private final ObjectMapper mapper = new ObjectMapper();

    private void registrar(long id, TipoInteracao tipo, Integer dias) {
        interacoes.save(Interacao.builder().projetoId(id).projetoTitulo("Projeto")
            .tipo(tipo).data(dias == null ? null : LocalDateTime.now().minusDays(dias)).build());
    }

    private void executar() {
        new AutoAtendimentoCancelamentoHelper(mock(HistoricoService.class), acoes, telegram, mapper,
            mock(AutoAtendimentoCancelamentoHelper.Hooks.class)).cancelarPropostasAntigas(7);
    }

    @Test
    void selecionaPorDataERespostaMesmoForaDasUltimasCem() {
        registrar(1, TipoInteracao.PROPOSTA_ENVIADA, 8);
        registrar(1, TipoInteracao.PROPOSTA_ENVIADA, 9);
        registrar(1, TipoInteracao.MENSAGEM_RECEBIDA, 10);
        registrar(2, TipoInteracao.PROPOSTA_ENVIADA, 8);
        registrar(2, TipoInteracao.MENSAGEM_RECEBIDA, 6);
        registrar(3, TipoInteracao.PROPOSTA_ENVIADA, 61);
        registrar(4, TipoInteracao.PROPOSTA_ENVIADA, null);
        registrar(5, TipoInteracao.PROPOSTA_ENVIADA, 6);
        for (int i = 0; i < 100; i++) {
            registrar(1, TipoInteracao.FEEDBACK_RECEBIDO, 1);
        }
        executar();
        assertThat(acoes.findAll()).extracting(AcaoPendente::getProjetoId).containsExactly(1L);
        AcaoPendente acao = acoes.findAll().get(0);
        assertThat(acao.getTipo()).isEqualTo(TipoAcaoPendente.CANCELAR_PROPOSTA);
        acao.setStatus(StatusAcaoPendente.REJEITADA);
        acoes.saveAndFlush(acao);
        executar();
        assertThat(acoes.count()).isEqualTo(1);
    }

    @Test
    void limitaCadaRodadaAVinteNovasPendencias() {
        for (int i = 1; i <= 21; i++) {
            registrar(i, TipoInteracao.PROPOSTA_ENVIADA, 8);
        }
        executar();
        assertThat(acoes.count()).isEqualTo(20);
        executar();
        assertThat(acoes.count()).isEqualTo(21);
    }

    @Test
    void excluiFreelancerBrAntesDeLimitarARodada() {
        for (long id = 1; id <= 20; id++) {
            interacoes.save(Interacao.builder().plataforma(PlataformaFreela.FREELANCER_BR)
                .projetoId(id).projetoTitulo("Projeto").tipo(TipoInteracao.PROPOSTA_ENVIADA)
                .data(LocalDateTime.now().minusDays(9)).build());
        }
        registrar(21, TipoInteracao.PROPOSTA_ENVIADA, 8);
        executar();
        assertThat(acoes.findAll()).extracting(AcaoPendente::getProjetoId).containsExactly(21L);
    }

    @Test
    void cancelamentoSemMensagemChegaAoTelegramEExecutaAposAprovacao() throws Exception {
        registrar(1, TipoInteracao.PROPOSTA_ENVIADA, 8);
        executar();
        AcaoPendente acao = acoes.findAll().get(0);
        new AutoAtendimentoAcaoPendenteManager(acoes, mapper, null, null, telegram,
            new TelegramMessageFormatter(), null).notificarAcaoPendente(acao);
        verify(telegram).enviarAcaoPendenteComBotoes(argThat(texto ->
            texto.contains("Aprove para cancelar a proposta") && !texto.contains("Reescreva ou ensine")), eq(acao.getId()));

        var policy = new OperationalSafetyPolicy();
        var adapter = mock(MarketplaceAdapter.class);
        var registry = mock(MarketplaceAdapterRegistry.class);
        when(registry.para(PlataformaFreela.FREELAS_99)).thenReturn(adapter);
        when(adapter.cancelarProposta(1L)).thenReturn(true);
        var executor = new AutoAtendimentoActionExecutor(mapper, policy, registry, null,
            mock(AutoAtendimentoActionExecutor.Hooks.class), true, false);
        var hooks = mock(AutoAtendimentoFeedbackHandler.Hooks.class);
        doAnswer(inv -> {
            executor.executar(inv.getArgument(0));
            return null;
        }).when(hooks).executarAcao(any());
        var aprendizado = new AutoAtendimentoAprendizadoHelper(mock(AprendizadoService.class),
            new QualidadeRascunhoServiceImpl(), new ModoEnsinamentoPolicyServiceImpl(acoes));
        new AutoAtendimentoFeedbackHandler(acoes, mapper, null, policy,
            new MensagemClienteGuardServiceImpl(null, null), aprendizado, hooks, true, false)
            .processarFeedback(acao.getId(), true, "Confirmado");

        verify(adapter).cancelarProposta(1L);
        assertThat(acoes.findById(acao.getId()).orElseThrow().getStatus()).isEqualTo(StatusAcaoPendente.EXECUTADA);
    }
}
