package com.freelasatende.scheduler;

import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.service.impl.LoginAssistidoAutoTrigger;
import com.freelasatende.service.impl.MarketplaceAdapterRegistry;
import com.freelasatende.service.impl.SystemHealthTracker;
import com.freelasatende.service.interfaceServico.AutoAtendimentoService;
import com.freelasatende.service.interfaceServico.ControleOperacionalService;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.service.interfaceServico.MarketplaceCapabilities;
import com.freelasatende.service.interfaceServico.TelegramService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pausa do operador, limite de conexoes por plataforma e alerta de falha continua. */
class PollingSchedulerPausaELimiteTest {

    private final AutoAtendimentoService atendimento = mock(AutoAtendimentoService.class);
    private final TelegramService telegram = mock(TelegramService.class);
    private final GerenciadorConexoesService conexoes = mock(GerenciadorConexoesService.class);
    private final MarketplaceAdapter freelas99 = adapter(PlataformaFreela.FREELAS_99, true);
    private final MarketplaceAdapter workana = adapter(PlataformaFreela.WORKANA, false);
    private PollingScheduler scheduler;

    @BeforeEach
    void preparar() {
        when(conexoes.temConexoesDisponiveis()).thenReturn(true);
        scheduler = new PollingScheduler(
            new MarketplaceAdapterRegistry(List.of(freelas99, workana),
                PlataformaFreela.FREELAS_99.key() + "," + PlataformaFreela.WORKANA.key()),
            atendimento, telegram, conexoes, mock(ControleOperacionalService.class),
            mock(LoginAssistidoAutoTrigger.class), mock(InteracaoRepository.class), new AlertaSessaoManual(telegram));
    }

    @Test
    @DisplayName("Pausa manual com o modo AUTO ligado vale ate o operador retomar")
    void pausaManualNaoEDesfeitaPeloAuto() {
        scheduler.ativarAuto();
        scheduler.pausar();

        scheduler.verificarProjetos();

        assertTrue(scheduler.isPausado());
        verify(workana, never()).buscarProjetosNovos();

        scheduler.retomar();
        scheduler.verificarProjetos();

        assertFalse(scheduler.isPausado());
        verify(workana).buscarProjetosNovos();
    }

    @Test
    @DisplayName("Limite diario do 99Freelas nao para as plataformas que nao gastam conexao")
    void limiteDeUmaPlataformaNaoParaAsOutras() {
        when(conexoes.temConexoesDisponiveis()).thenReturn(false);

        scheduler.verificarProjetos();

        verify(freelas99, never()).buscarProjetosNovos();
        verify(workana).buscarProjetosNovos();
    }

    @Test
    @DisplayName("Plataforma que falha em todo ciclo chega ao alerta de erros consecutivos")
    void falhaContinuaChegaAoAlerta() {
        when(workana.buscarProjetosNovos()).thenThrow(new IllegalStateException("resposta inesperada"));

        for (int ciclo = 0; ciclo < 12; ciclo++) {
            scheduler.verificarProjetos();
        }

        verify(telegram, atLeastOnce()).enviarNotificacao(contains("erros consecutivos"));
    }

    @Test
    @DisplayName("Contador de erros de hoje recomeca no dia seguinte")
    void contadorDeHojeRecomecaNoDiaSeguinte() {
        SystemHealthTracker saude = new SystemHealthTracker();
        saude.registrarErro("IA", "1", "falhou");
        assertEquals(1, saude.getTotalErrosHoje());

        ReflectionTestUtils.setField(saude, "diaDosContadores", new AtomicReference<>(LocalDate.now().minusDays(1)));

        assertEquals(0, saude.getTotalErrosHoje());
    }

    private static MarketplaceAdapter adapter(PlataformaFreela plataforma, boolean gastaConexao) {
        MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(plataforma);
        when(adapter.verificarLogin()).thenReturn(true);
        when(adapter.buscarProjetosNovos()).thenReturn(List.of());
        when(adapter.capabilities()).thenReturn(
            new MarketplaceCapabilities(true, false, true, false, false, gastaConexao, false));
        return adapter;
    }
}
