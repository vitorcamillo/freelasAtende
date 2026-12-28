package com.freelasatende.scheduler;

import com.freelasatende.service.impl.ResultadoLance99Service;
import com.freelasatende.service.impl.RevisaoLance99Service;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

class Lance99SchedulerTest {
    private final PollingScheduler polling = mock(PollingScheduler.class);
    private final RevisaoLance99Service service = mock(RevisaoLance99Service.class);
    private final ResultadoLance99Service resultados = mock(ResultadoLance99Service.class);
    private final Lance99Scheduler scheduler = new Lance99Scheduler(polling, service, resultados);

    @Test
    void desligado() {
        ReflectionTestUtils.setField(scheduler, "schedulingEnabled", false);
        scheduler.revisar();
        scheduler.atualizarTabela();
        scheduler.conferirResultados();
        scheduler.resumoSemanal();
        verifyNoInteractions(polling, service, resultados);
    }

    @Test
    void inboxSuspensaOuEmCooldown() {
        ReflectionTestUtils.setField(scheduler, "schedulingEnabled", true);
        when(polling.podeSincronizarInbox()).thenReturn(false, true);
        when(polling.sessaoEmCooldown(FREELAS_99)).thenReturn(true);
        scheduler.revisar();
        scheduler.revisar();
        verify(polling).sessaoEmCooldown(FREELAS_99);
        verifyNoInteractions(service);
        scheduler.conferirResultados();
        verifyNoInteractions(resultados);
    }

    @Test
    void excecoesNaoEscapam() {
        ReflectionTestUtils.setField(scheduler, "schedulingEnabled", true);
        when(polling.podeSincronizarInbox()).thenReturn(true);
        doThrow(new IllegalStateException()).when(service).revisar(any());
        doThrow(new IllegalStateException()).when(service).atualizarTabela(any());
        assertDoesNotThrow(scheduler::revisar);
        assertDoesNotThrow(scheduler::atualizarTabela);
        doThrow(new IllegalStateException()).when(resultados).conferir(any());
        doThrow(new IllegalStateException()).when(resultados).resumoSemanal(any());
        assertDoesNotThrow(scheduler::conferirResultados);
        assertDoesNotThrow(scheduler::resumoSemanal);
        verify(resultados).conferir(any());
        verify(resultados).resumoSemanal(any());
        verify(service).revisar(any());
        verify(service).atualizarTabela(any());
    }
}
