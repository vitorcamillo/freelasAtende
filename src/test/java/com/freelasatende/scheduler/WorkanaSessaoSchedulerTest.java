package com.freelasatende.scheduler;

import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.service.impl.LoginAssistidoAutoTrigger;
import com.freelasatende.service.impl.MarketplaceAdapterRegistry;
import com.freelasatende.service.interfaceServico.AutoAtendimentoService;
import com.freelasatende.service.interfaceServico.ControleOperacionalService;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.service.interfaceServico.TelegramService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkanaSessaoSchedulerTest {

    @Mock private AutoAtendimentoService autoAtendimentoService;
    @Mock private TelegramService telegramService;
    @Mock private GerenciadorConexoesService gerenciadorConexoes;
    @Mock private ControleOperacionalService controleOperacionalService;
    @Mock private LoginAssistidoAutoTrigger loginAssistidoAutoTrigger;
    @Mock private InteracaoRepository interacaoRepository;

    @Test
    void comLoginAutomaticoDisparaLoginEAvisaAposDuasFalhas() {
        when(loginAssistidoAutoTrigger.loginAutomaticoDisponivel("WORKANA")).thenReturn(true);
        doThrow(new IllegalStateException("Workana inbox retornou HTTP 401"))
            .when(autoAtendimentoService).sincronizarInbox(any(), anyInt(), any());
        PollingScheduler scheduler = criarPollingScheduler();

        scheduler.sincronizarInboxDaPlataforma(PlataformaFreela.WORKANA, ModoSistema.ENSINAMENTO);
        scheduler.sincronizarInboxDaPlataforma(PlataformaFreela.WORKANA, ModoSistema.ENSINAMENTO);

        verify(loginAssistidoAutoTrigger, times(2)).dispararSeSessaoInvalida("inbox:WORKANA");
        verify(telegramService, times(1)).enviarNotificacao(contains("Workana"));
    }

    @Test
    void semLoginAutomaticoSoAvisaManual() {
        when(loginAssistidoAutoTrigger.loginAutomaticoDisponivel("WORKANA")).thenReturn(false);
        doThrow(new IllegalStateException("Workana inbox retornou HTTP 401"))
            .when(autoAtendimentoService).sincronizarInbox(any(), anyInt(), any());
        PollingScheduler scheduler = criarPollingScheduler();

        scheduler.sincronizarInboxDaPlataforma(PlataformaFreela.WORKANA, ModoSistema.ENSINAMENTO);
        scheduler.sincronizarInboxDaPlataforma(PlataformaFreela.WORKANA, ModoSistema.ENSINAMENTO);

        verify(loginAssistidoAutoTrigger, never()).dispararSeSessaoInvalida(any());
        verify(telegramService, times(1)).enviarNotificacao(contains("Workana"));
    }

    private PollingScheduler criarPollingScheduler() {
        MarketplaceAdapterRegistry registry = new MarketplaceAdapterRegistry(List.of());
        return new PollingScheduler(
            registry,
            autoAtendimentoService,
            telegramService,
            gerenciadorConexoes,
            controleOperacionalService,
            loginAssistidoAutoTrigger,
            interacaoRepository,
            new AlertaSessaoManual(telegramService)
        );
    }
}
