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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Projeto sem primeiro contato por problema passageiro volta a ser tentado quando a plataforma volta. */
class AutoAtendimentoProjetoNaoSePerdeTest extends AutoAtendimentoServiceImplTestSupport {

    private Long id;

    @BeforeEach
    void escritaReal() {
        habilitarEscritaRealMockada();
        when(gerenciadorConexoesService.temConexoesDisponiveis()).thenReturn(true);
        projetoRepository.deleteAll();
        id = sequencia.incrementAndGet();
    }

    @ParameterizedTest
    @EnumSource(value = MarketplaceAdapterErrorType.class, names = {"FALHA_AUTENTICACAO", "FALHA_REDE"})
    @DisplayName("Primeiro contato que nao saiu por sessao ou rede e enviado uma vez quando a plataforma volta")
    void falhaPassageiraNaoDescartaOProjeto(MarketplaceAdapterErrorType tipo) {
        falharEnvio(tipo);

        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);

        assertNotEquals(Boolean.TRUE, projetoRepository.findById(id).orElseThrow().getFoiProcessado());
        assertEquals(0, acaoPendenteRepository.countByStatus(StatusAcaoPendente.PENDENTE));

        doReturn(true).when(scraperService).enviarPergunta(anyLong(), anyString());
        passar(2);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        passar(2);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);

        verify(scraperService, times(2)).enviarPergunta(eq(id), anyString());
        assertEquals(Boolean.TRUE, projetoRepository.findById(id).orElseThrow().getFoiProcessado());
    }

    @Test
    @DisplayName("Com a sessao expirada, a plataforma descansa antes de gastar IA com outro projeto")
    void sessaoExpiradaSeguraAPlataformaPorUmTempo() {
        falharEnvio(MarketplaceAdapterErrorType.FALHA_AUTENTICACAO);
        autoAtendimentoService.processarProjeto(projetoBase(id), ModoSistema.REGULAR);
        Long outro = sequencia.incrementAndGet();

        autoAtendimentoService.processarProjeto(projetoBase(outro), ModoSistema.REGULAR);
        verify(scraperService, times(1)).enviarPergunta(anyLong(), anyString());

        passar(2);
        autoAtendimentoService.processarProjeto(projetoBase(outro), ModoSistema.REGULAR);
        verify(scraperService, times(1)).enviarPergunta(eq(outro), anyString());
    }

    private void falharEnvio(MarketplaceAdapterErrorType tipo) {
        doThrow(new MarketplaceAdapterException(PlataformaFreela.padrao(), tipo, "99Freelas fora do ar"))
            .when(scraperService).enviarPergunta(anyLong(), anyString());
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
            acaoPendenteRepository.save(acao);
        }
    }

    private Projeto projetoBase(Long idDoProjeto) {
        Projeto projeto = projetoBase();
        projeto.setId(idDoProjeto);
        return projeto;
    }
}
