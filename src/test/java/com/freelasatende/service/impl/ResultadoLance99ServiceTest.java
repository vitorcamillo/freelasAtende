package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.ResultadoLance;
import com.freelasatende.model.enums.SituacaoLance;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.repository.ResultadoLanceRepository;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.service.interfaceServico.TelegramService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.model.enums.SituacaoLance.*;
import static org.mockito.Mockito.*;

class ResultadoLance99ServiceTest {
    private final Lance99Service lance = mock(Lance99Service.class);
    private final AcaoPendenteRepository acoes = mock(AcaoPendenteRepository.class);
    private final ResultadoLanceRepository resultados = mock(ResultadoLanceRepository.class);
    private final InteracaoRepository interacoes = mock(InteracaoRepository.class);
    private final MarketplaceAdapterRegistry registry = mock(MarketplaceAdapterRegistry.class);
    private final MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
    private final TelegramService telegram = mock(TelegramService.class);
    private final ResultadoLance99Service service = new ResultadoLance99Service(lance, acoes, resultados,
        interacoes, registry, telegram, new ObjectMapper());
    private final LocalDateTime agora = LocalDateTime.now();

    private void preparar(Long... ids) {
        ReflectionTestUtils.setField(service, "perfil", "eu");
        when(lance.ativo(FREELAS_99)).thenReturn(true);
        when(registry.para(FREELAS_99)).thenReturn(adapter);
        when(resultados.save(any())).thenAnswer(i -> i.getArgument(0));
        var lista = List.of(ids).stream().map(id -> AcaoPendente.builder().projetoId(id)
            .dataAtualizacao(agora.minusDays(1)).payloadJson("""
                {"tituloProjeto":"Loja | Projeto","valorProposto":100,"mediaMercado":90,"prazoDias":5}
                """).build()).toList();
        when(acoes.buscarLancesSemResultado(FREELAS_99, agora.minusDays(30), agora.minusHours(3),
            PageRequest.of(0, 10))).thenReturn(lista);
    }

    @Test
    void abertoAtualizaResposta() {
        preparar(1L);
        when(adapter.lerSituacaoLance(any(), eq("eu"))).thenReturn(ABERTO);
        when(interacoes.existsByPlataformaAndProjetoIdAndTipo(FREELAS_99, 1L,
            TipoInteracao.MENSAGEM_RECEBIDA)).thenReturn(true);
        service.conferir(agora);
        verify(resultados).conferir(1L, true, agora);
        verify(resultados, never()).encerrar(any(), any(), any());
        verifyNoInteractions(telegram);
    }

    @Test
    void soAvisaQuemEncerrou() {
        preparar(1L, 2L);
        when(adapter.lerSituacaoLance(any(), eq("eu"))).thenReturn(GANHO);
        when(resultados.encerrar(1L, GANHO, agora)).thenReturn(1);
        service.conferir(agora);
        verify(resultados).encerrar(2L, GANHO, agora);
        verify(telegram).enviarNotificacao("Voce ganhou o projeto no 99Freelas: Loja | lance R$ 100");
        verifyNoMoreInteractions(telegram);
    }

    @Test
    void falhaNaoViraPerdaESegueParaPerdaReal() {
        preparar(1L, 2L);
        when(adapter.lerSituacaoLance(any(), eq("eu"))).thenThrow(new IllegalStateException()).thenReturn(PERDIDO);
        when(resultados.encerrar(2L, PERDIDO, agora)).thenReturn(1);
        service.conferir(agora);
        verify(resultados).conferir(1L, false, agora);
        verify(resultados, never()).encerrar(eq(1L), any(), any());
        verify(resultados).encerrar(2L, PERDIDO, agora);
        verifyNoInteractions(telegram);
    }

    @Test
    void desligadoOuSemPerfil() {
        ReflectionTestUtils.setField(service, "perfil", "eu");
        service.conferir(agora);
        when(lance.ativo(FREELAS_99)).thenReturn(true);
        ReflectionTestUtils.setField(service, "perfil", " ");
        service.conferir(agora);
        verifyNoInteractions(acoes, registry, resultados, telegram);
    }

    @Test
    void resumoVazio() {
        service.resumoSemanal(agora);
        verifyNoInteractions(telegram);
    }

    @Test
    void resumo() {
        when(resultados.findByEnviadoEmGreaterThanEqual(agora.minusDays(30))).thenReturn(
            List.of(SituacaoLance.values()).stream().map(s -> ResultadoLance.builder().situacao(s)
                .respondido(s == ABERTO).media(s == GANHO || s == CANCELADO ? BigDecimal.TEN : null)
                .build()).toList());
        service.resumoSemanal(agora);
        verify(telegram).enviarNotificacao("""
            Lances do 99Freelas nos ultimos 30 dias: 5 enviados
            Ganhos: 1 | Perdidos: 1 | Cancelados: 1 | Encerrados sem vencedor visivel: 1 | Em aberto: 1
            Clientes que responderam: 1
            Com media do site: 1 ganhos de 1 decididos
            Sem media (tabela): 0 ganhos de 1 decididos""");
    }
}
