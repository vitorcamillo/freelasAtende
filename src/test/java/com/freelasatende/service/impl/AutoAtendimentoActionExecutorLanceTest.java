package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Proposta;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.service.interfaceServico.MarketplaceCapabilities;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.service.impl.MarketplaceAdapterErrorType.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AutoAtendimentoActionExecutorLanceTest {
    private final MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
    private final GerenciadorConexoesService conexoes = mock(GerenciadorConexoesService.class);

    private void executar(PlataformaFreela plataforma) throws Exception {
        when(adapter.plataforma()).thenReturn(plataforma);
        when(adapter.capabilities()).thenReturn(new MarketplaceCapabilities(
            true, true, true, true, false, plataforma == FREELAS_99, false));
        var mapper = new ObjectMapper();
        var executor = new AutoAtendimentoActionExecutor(mapper, new OperationalSafetyPolicy(),
            new MarketplaceAdapterRegistry(List.of(adapter), plataforma.name()), conexoes,
            mock(AutoAtendimentoActionExecutor.Hooks.class), true, false);
        var payload = PropostaPayload.builder().plataforma(plataforma).projetoId(42L)
            .mensagem("Proposta").prazoDias(8).build();
        executor.executar(AcaoPendente.builder().plataforma(plataforma).projetoId(42L)
            .tipo(TipoAcaoPendente.ENVIAR_PROPOSTA).payloadJson(mapper.writeValueAsString(payload)).build());
    }

    @Test
    void reservaAntesDeRepassarPrazo() throws Exception {
        when(conexoes.reservarConexao()).thenReturn(true);
        when(adapter.enviarProposta(any(), any())).thenAnswer(i -> i.getArgument(1));
        executar(FREELAS_99);
        var ordem = inOrder(conexoes, adapter);
        ordem.verify(conexoes).verificarResetDiario();
        ordem.verify(conexoes).reservarConexao();
        var proposta = ArgumentCaptor.forClass(Proposta.class);
        ordem.verify(adapter).enviarProposta(any(), proposta.capture());
        assertEquals(8, proposta.getValue().getPrazoDias());
    }

    @Test
    void semConexoesNaoReserva() throws Exception {
        when(adapter.enviarProposta(any(), any())).thenAnswer(i -> i.getArgument(1));
        executar(PlataformaFreela.WORKANA);
        verify(adapter).enviarProposta(any(), any());
        verifyNoInteractions(conexoes);
    }

    @Test
    void limiteLocalImpedeEnvio() {
        assertThrows(LimiteDiarioLocalException.class, () -> executar(FREELAS_99));
        verify(adapter, never()).enviarProposta(any(), any());
    }

    private void falhar(MarketplaceAdapterErrorType tipo) {
        when(conexoes.reservarConexao()).thenReturn(true);
        var erro = new MarketplaceAdapterException(FREELAS_99, tipo, "Falha");
        when(adapter.enviarProposta(any(), any())).thenThrow(erro);
        assertSame(erro, assertThrows(MarketplaceAdapterException.class, () -> executar(FREELAS_99)));
        verify(conexoes).reservarConexao();
    }

    @Test
    void devolveQuandoNadaSaiu() {
        falhar(FALHA_REDE);
        verify(conexoes).devolverConexao(notNull());
    }

    @Test
    void marcaLimiteRemotoEDevolve() {
        falhar(LIMITE_CONEXOES);
        verify(conexoes).marcarLimiteRemotoExterno(FREELAS_99);
        verify(conexoes).devolverConexao(notNull());
    }

    @Test
    void mantemReservaQuandoIncerto() {
        falhar(ENVIO_INCERTO);
        verify(conexoes, never()).devolverConexao(any());
    }
}
