package com.freelasatende.service.impl;

import com.freelasatende.model.entity.MediaLance;
import com.freelasatende.model.entity.PrecoReferencia;
import com.freelasatende.model.enums.TipoServico;
import com.freelasatende.repository.MediaLanceRepository;
import com.freelasatende.repository.PrecoReferenciaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Optional;
import java.util.stream.Stream;

import static com.freelasatende.model.enums.TipoServico.AJUSTE;
import static com.freelasatende.model.enums.TipoServico.SITE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TabelaPrecoLanceServiceTest {

    private final MediaLanceRepository medias = mock(MediaLanceRepository.class);
    private final PrecoReferenciaRepository precos = mock(PrecoReferenciaRepository.class);
    private final TabelaPrecoLanceService servico = new TabelaPrecoLanceService(medias, precos);
    private final LocalDateTime agora = LocalDateTime.of(2026, 12, 28, 9, 0);
    private final LocalDateTime anterior = agora.minusDays(7).plusSeconds(1); // cron adiantado

    private void amostras(TipoServico tipo, String... valores) {
        when(medias.findByTipoAndColetadaEmGreaterThanEqual(tipo, agora.minusDays(90)))
            .thenReturn(Stream.of(valores).map(v -> MediaLance.builder()
                .media(new BigDecimal(v)).coletadaEm(agora.minusDays(90)).build()).toList());
    }

    private void dez(TipoServico tipo, String valor) {
        amostras(tipo, Collections.nCopies(10, valor).toArray(String[]::new));
    }

    private void referencia(String valor, LocalDateTime data) {
        when(precos.findById(AJUSTE)).thenReturn(Optional.of(PrecoReferencia.builder()
            .tipo(AJUSTE).valor(new BigDecimal(valor)).atualizadoEm(data).build()));
    }

    @Test
    void ignoraDadosInvalidos() {
        servico.registrarMedia(null, SITE, BigDecimal.ONE);
        servico.registrarMedia(1L, null, BigDecimal.ONE);
        servico.registrarMedia(1L, SITE, null);
        servico.registrarMedia(1L, SITE, BigDecimal.ZERO);
        servico.registrarMedia(1L, SITE, BigDecimal.ONE.negate());
        verifyNoInteractions(medias);
    }

    @Test
    void atualizaMesmoProjeto() {
        var registro = MediaLance.builder().projetoId(1L).tipo(SITE).build();
        when(medias.findByProjetoId(1L)).thenReturn(Optional.of(registro));
        servico.registrarMedia(1L, AJUSTE, BigDecimal.TEN);
        verify(medias).saveAndFlush(same(registro));
        assertEquals(AJUSTE, registro.getTipo());
        assertEquals(BigDecimal.TEN, registro.getMedia());
        assertNotNull(registro.getColetadaEm());
    }

    @Test
    void toleraInsercaoConcorrenteDaMedia() {
        when(medias.findByProjetoId(1L)).thenReturn(Optional.empty())
            .thenReturn(Optional.of(new MediaLance()));
        when(medias.saveAndFlush(any(MediaLance.class))).thenThrow(new DataIntegrityViolationException("duplicado"));
        servico.registrarMedia(1L, SITE, BigDecimal.TEN);
        verify(medias, times(2)).findByProjetoId(1L);
    }

    @Test
    void noveNaoBastam() {
        amostras(AJUSTE, Collections.nCopies(9, "400").toArray(String[]::new));
        assertTrue(servico.atualizarSemanal(agora).isEmpty());
        verify(precos, never()).inserir(anyString(), any(), anyInt(), any());
    }

    @Test
    void dezUsamMediaDosCentraisMesmoComExtremo() {
        amostras(AJUSTE, "50000", "250", "100", "290", "200", "300", "310", "320", "150", "180");
        var mudanca = servico.atualizarSemanal(agora).get(0);
        assertEquals(new TabelaPrecoLanceService.MudancaPreco(AJUSTE, AJUSTE.precoInicial(),
            new BigDecimal("243.00"), 10), mudanca);
        verify(precos).inserir("AJUSTE", mudanca.para(), 10, agora);
    }

    @Test
    void medianaImparArredondaMeioCentavoParaCima() {
        amostras(AJUSTE, "1", "2", "3", "4", "5", "280.05", "300", "310", "320", "330", "50000");
        assertEquals(new BigDecimal("252.05"), servico.atualizarSemanal(agora).get(0).para());
    }

    @Test
    void limitaAltaEQueda() {
        dez(AJUSTE, "500");
        dez(SITE, "100");
        var mudancas = servico.atualizarSemanal(agora);
        assertEquals(new BigDecimal("287.50"), mudancas.get(0).para());
        assertEquals(new BigDecimal("765.00"), mudancas.get(mudancas.size() - 1).para());
    }

    @Test
    void respeitaPisoNaConsultaENaAtualizacao() {
        assertEquals(AJUSTE.precoInicial(), servico.precoAtual(AJUSTE));
        referencia("100", anterior);
        assertEquals(AJUSTE.piso(), servico.precoAtual(AJUSTE));
        referencia("160", anterior);
        dez(AJUSTE, "10");
        var piso = new BigDecimal("150.00");
        when(precos.atualizarSeInalterado(AJUSTE, piso, 10, agora, anterior)).thenReturn(1);
        assertEquals(piso, servico.atualizarSemanal(agora).get(0).para());
    }

    @Test
    void naoRepeteNaMesmaSemana() {
        referencia("250", agora.minusDays(6).plusSeconds(1));
        assertTrue(servico.atualizarSemanal(agora).isEmpty());
        verify(medias, never()).findByTipoAndColetadaEmGreaterThanEqual(eq(AJUSTE), any());
    }

    @Test
    void naoAnunciaAtualizacaoPerdida() {
        referencia("250", anterior);
        dez(AJUSTE, "300");
        when(precos.atualizarSeInalterado(AJUSTE, new BigDecimal("270.00"), 10, agora, anterior)).thenReturn(0);
        assertTrue(servico.atualizarSemanal(agora).isEmpty());
        verify(precos).atualizarSeInalterado(AJUSTE, new BigDecimal("270.00"), 10, agora, anterior);
    }

    @Test
    void registraSemanaSemAnunciarValorIgual() {
        dez(SITE, "1000");
        assertTrue(servico.atualizarSemanal(agora).isEmpty());
        verify(precos).inserir("SITE", new BigDecimal("900.00"), 10, agora);
    }

    @Test
    void insercaoConcorrenteNaoImpedeOutroTipo() {
        dez(AJUSTE, "300");
        dez(SITE, "900");
        doThrow(new DataIntegrityViolationException("duplicado")).when(precos)
            .inserir("AJUSTE", new BigDecimal("270.00"), 10, agora);
        var mudancas = servico.atualizarSemanal(agora);
        assertEquals(1, mudancas.size());
        assertEquals(SITE, mudancas.get(0).tipo());
    }
}
