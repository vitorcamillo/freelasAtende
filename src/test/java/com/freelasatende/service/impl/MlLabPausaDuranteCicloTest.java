package com.freelasatende.service.impl;

import com.freelasatende.model.entity.MlLabRun;
import com.freelasatende.model.enums.MlLabRunStatus;
import com.freelasatende.repository.MlLabAgentRepository;
import com.freelasatende.repository.MlLabRunRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class MlLabPausaDuranteCicloTest {
    @ParameterizedTest
    @EnumSource(value = MlLabRunStatus.class, names = {"PAUSADO", "PARADO"})
    void pedidoNoUltimoCicloPrevaleceSobreConclusao(MlLabRunStatus pedido) {
        var runs = mock(MlLabRunRepository.class);
        var agents = mock(MlLabAgentRepository.class);
        var corpus = mock(MlLabCorpusService.class);
        var runner = mock(MlLabCycleRunner.class);
        var service = new MlLabServiceImpl(runs, agents, mock(), mock(), mock(), mock(), mock(), mock(), corpus);
        ReflectionTestUtils.setField(service, "cycleRunner", runner);
        ReflectionTestUtils.setField(service, "viewMapper", mock(MlLabViewMapper.class));
        var run = MlLabRun.builder().id(1L).status(MlLabRunStatus.CRIADO).totalCiclos(1).ciclosConcluidos(0).build();
        when(runs.findById(1L)).thenReturn(Optional.of(run));
        when(agents.countByRunId(1L)).thenReturn(30L);
        when(corpus.carregar()).thenReturn(new MlLabCorpusService.Snapshot("resumo", List.of()));
        when(runner.gerarCenarios("resumo")).thenReturn(List.of("cenario"));
        doAnswer(invocation -> {
            if (pedido == MlLabRunStatus.PAUSADO) service.pausarRun(1L);
            else service.pararRun(1L);
            run.setCiclosConcluidos(1);
            return null;
        }).when(runner).executarCiclo(eq(run), eq(1), eq("cenario"), any(), any());

        service.iniciarRun(1L);

        assertEquals(pedido, run.getStatus());
        assertEquals(1, run.getCiclosConcluidos());
    }
}
