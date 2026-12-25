package com.freelasatende.service.impl;

import com.freelasatende.repository.AcaoPendenteRepository;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/** Repositorio simulado em que ninguem disputa a acao: toda gravacao condicional encontra a linha. */
final class RepositorioDeAcoesMock {

    private RepositorioDeAcoesMock() {
    }

    static AcaoPendenteRepository semDisputa() {
        AcaoPendenteRepository repositorio = mock(AcaoPendenteRepository.class);
        lenient().when(repositorio.transicaoAtomicaDeStatus(any(), any(), any(), any())).thenReturn(1);
        lenient().when(repositorio.encerrarPendente(any(), any(), any(), any())).thenReturn(1);
        lenient().when(repositorio.encerrarPendenteIntocada(any(), any(), any(), any(), any())).thenReturn(1);
        lenient().when(repositorio.atualizarRascunhoPendente(any(), any(), any(), any(), any())).thenReturn(1);
        lenient().when(repositorio.devolverAprovada(any(), any(), any(), any())).thenReturn(1);
        lenient().when(repositorio.registrarTelegram(any(), any(), any(), any())).thenReturn(1);
        return repositorio;
    }
}
