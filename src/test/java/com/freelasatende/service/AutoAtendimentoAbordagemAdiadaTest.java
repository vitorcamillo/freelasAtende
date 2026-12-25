package com.freelasatende.service;

import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.service.impl.MarketplaceAdapterErrorType;
import com.freelasatende.service.impl.MarketplaceAdapterException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Fila dos projetos adiados: so o que com certeza nao saiu volta, e so enquanto ainda vale a pena. */
class AutoAtendimentoAbordagemAdiadaTest extends AutoAtendimentoServiceImplTestSupport {

    private static final PlataformaFreela PLATAFORMA = PlataformaFreela.padrao();

    private Long id;

    @BeforeEach
    void escritaReal() {
        habilitarEscritaRealMockada();
        when(gerenciadorConexoesService.temConexoesDisponiveis()).thenReturn(true);
        projetoRepository.deleteAll();
        id = sequencia.incrementAndGet();
    }

    @Test
    @DisplayName("Projeto adiado volta pela fila da propria plataforma ate ser enviado")
    void projetoAdiadoVoltaPelaFilaDaPlataforma() {
        falharEnvio(MarketplaceAdapterErrorType.FALHA_AUTENTICACAO);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);

        assertEquals(List.of(id), adiados(PLATAFORMA));
        assertTrue(adiados(PlataformaFreela.WORKANA).isEmpty());

        doReturn(true).when(scraperService).enviarPergunta(anyLong(), anyString());
        passar(2);
        autoAtendimentoService.abordagensAdiadas(PLATAFORMA)
            .forEach(adiado -> autoAtendimentoService.processarProjeto(adiado, ModoSistema.REGULAR));

        verify(scraperService, times(2)).enviarPergunta(eq(id), anyString());
        assertTrue(adiados(PLATAFORMA).isEmpty());
    }

    @Test
    void limiteLocalEntraNaFilaEExpiraEmUmDia() {
        when(gerenciadorConexoesService.reservarConexao()).thenReturn(false);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        assertEquals(List.of(id), adiados(PLATAFORMA));
        passar(25);
        when(gerenciadorConexoesService.reservarConexao()).thenReturn(true);
        assertTrue(adiados(PLATAFORMA).isEmpty());
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        verify(scraperService, times(0)).enviarPergunta(anyLong(), anyString());
    }

    @Test
    @DisplayName("Depois de um dia o projeto ja esfriou e sai da fila")
    void projetoAntigoSaiDaFila() {
        falharEnvio(MarketplaceAdapterErrorType.FALHA_REDE);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        assertEquals(List.of(id), adiados(PLATAFORMA));

        passar(25);

        assertTrue(adiados(PLATAFORMA).isEmpty());
    }

    @Test
    @DisplayName("Um projeto por ciclo, comecando pelo que espera ha mais tempo")
    void umPorCicloComecandoPeloMaisAntigo() {
        falharEnvio(MarketplaceAdapterErrorType.FALHA_REDE);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        passar(3);
        autoAtendimentoService.processarProjeto(projetoBase(sequencia.incrementAndGet()), ModoSistema.REGULAR);

        assertEquals(List.of(id), adiados(PLATAFORMA));
    }

    @Test
    @DisplayName("Envio sem confirmacao conclui o projeto: o cliente pode ter recebido")
    void envioSemConfirmacaoNaoERepetido() {
        falharEnvio(MarketplaceAdapterErrorType.ENVIO_INCERTO);

        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        passar(2);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);

        verify(scraperService, times(1)).enviarPergunta(eq(id), anyString());
        assertEquals(Boolean.TRUE, projetoRepository.findById(id).orElseThrow().getFoiProcessado());
        assertTrue(adiados(PLATAFORMA).isEmpty());
        assertTrue(acaoPendenteRepository.findByStatusOrderByDataCriacaoDesc(StatusAcaoPendente.ERRO).get(0)
            .getObservacaoUsuario().contains("confira a conversa"));
    }

    @Test
    @DisplayName("Falha nova nao renova o prazo contado do primeiro adiamento")
    void falhaNovaNaoRenovaOPrazo() {
        falharEnvio(MarketplaceAdapterErrorType.FALHA_REDE);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        passar(25);
        salvarFalhaRecente();

        assertTrue(adiados(PLATAFORMA).isEmpty());
        naoTentaDeNovo();
    }

    @Test
    @DisplayName("Recusa posterior a falha encerra a retentativa e libera a vaga do ciclo")
    void recusaPosteriorEncerraARetentativa() {
        falharEnvio(MarketplaceAdapterErrorType.FALHA_REDE);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        AcaoPendente recusada = salvarFalhaRecente();
        recusada.setStatus(StatusAcaoPendente.REJEITADA);
        recusada.setObservacaoUsuario("nao quero este cliente");
        acaoPendenteRepository.save(recusada);

        assertTrue(adiados(PLATAFORMA).isEmpty());
        naoTentaDeNovo();
    }

    private void naoTentaDeNovo() {
        for (Projeto gravado : projetoRepository.findAll()) {
            gravado.setDataProcessamento(LocalDateTime.now().minusHours(2));
            projetoRepository.save(gravado);
        }
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        verify(scraperService, times(1)).enviarPergunta(eq(id), anyString());
    }

    /** Copia a falha gravada como uma tentativa mais nova do mesmo projeto. */
    private AcaoPendente salvarFalhaRecente() {
        AcaoPendente falha = acaoPendenteRepository.findByStatusOrderByDataCriacaoDesc(StatusAcaoPendente.ERRO).get(0);
        return acaoPendenteRepository.save(AcaoPendente.builder()
            .plataforma(falha.getPlataforma()).projetoId(falha.getProjetoId()).tipo(falha.getTipo())
            .status(falha.getStatus()).resumo(falha.getResumo()).observacaoUsuario(falha.getObservacaoUsuario())
            .payloadJson(falha.getPayloadJson()).dataCriacao(LocalDateTime.now()).dataAtualizacao(LocalDateTime.now())
            .build());
    }

    private void falharEnvio(MarketplaceAdapterErrorType tipo) {
        doThrow(new MarketplaceAdapterException(PLATAFORMA, tipo, "99Freelas fora do ar"))
            .when(scraperService).enviarPergunta(anyLong(), anyString());
    }

    private List<Long> adiados(PlataformaFreela plataforma) {
        return autoAtendimentoService.abordagensAdiadas(plataforma).stream().map(Projeto::getId).toList();
    }

    /** Leva projetos e acoes gravados para {@code horas} atras, como se o tempo tivesse passado. */
    private void passar(int horas) {
        LocalDateTime quando = LocalDateTime.now().minusHours(horas);
        for (Projeto gravado : projetoRepository.findAll()) {
            gravado.setDataProcessamento(quando);
            projetoRepository.save(gravado);
        }
        for (AcaoPendente acao : acaoPendenteRepository.findAll()) {
            acao.setDataAtualizacao(quando);
            acao.setDataCriacao(quando);
            acaoPendenteRepository.save(acao);
        }
    }

    private Projeto projetoBase(Long idDoProjeto) {
        Projeto projeto = projetoBase();
        projeto.setId(idDoProjeto);
        return projeto;
    }
}
