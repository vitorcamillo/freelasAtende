package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.AvaliadorIaService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PropostaInicialFactoryTest {
    @Test
    void lanceSemTextoNaoViraPergunta() {
        var ia = mock(AvaliadorIaService.class);
        var lance = mock(Lance99Service.class);
        var projeto = Projeto.builder().plataforma(PlataformaFreela.FREELAS_99).build();
        var proposta = Proposta.builder().valorProposto(BigDecimal.TEN).build();
        when(lance.ativo(PlataformaFreela.FREELAS_99)).thenReturn(true);
        when(lance.sugerir(projeto)).thenReturn(proposta);
        when(ia.gerarTextoProposta(projeto, proposta)).thenReturn(" ");
        var acoes = mock(AcaoPendenteRepository.class);
        var fabrica = new PropostaInicialFactory(ia, lance, acoes);
        assertThrows(IllegalStateException.class, () -> fabrica.criar(projeto, ModoSistema.LIVRE));
        verify(ia, never()).sugerirProposta(any());
        verify(acoes).save(argThat(AbordagemAdiada::recuperavel));
    }

    @Test
    void soAdiaOLanceQuandoTentarDeNovoResolve() {
        var lance = mock(Lance99Service.class);
        var acoes = mock(AcaoPendenteRepository.class);
        var projeto = Projeto.builder().id(1L).plataforma(PlataformaFreela.FREELAS_99).build();
        when(lance.ativo(PlataformaFreela.FREELAS_99)).thenReturn(true);
        when(lance.sugerir(projeto))
            .thenThrow(new MarketplaceAdapterException(PlataformaFreela.FREELAS_99,
                MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL, Lance99Service.JA_EXISTE))
            .thenThrow(new MarketplaceAdapterException(PlataformaFreela.FREELAS_99,
                MarketplaceAdapterErrorType.FALHA_REDE, "timeout"));
        var fabrica = new PropostaInicialFactory(mock(AvaliadorIaService.class), lance, acoes);
        assertThrows(MarketplaceAdapterException.class, () -> fabrica.criar(projeto, ModoSistema.LIVRE));
        verifyNoInteractions(acoes);
        assertThrows(MarketplaceAdapterException.class, () -> fabrica.criar(projeto, ModoSistema.LIVRE));
        verify(acoes).save(argThat(a -> AbordagemAdiada.SEM_REDE.equals(a.getObservacaoUsuario())));
        var semPagina = new MarketplaceAdapterException(PlataformaFreela.FREELAS_99,
            MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL, "Pagina de lance indisponivel");
        when(acoes.countByPlataformaAndProjetoIdAndTipoAndStatusIn(any(), any(), any(), any())).thenReturn(3L, 4L);
        clearInvocations(acoes);
        AbordagemAdiada.adiarLance(acoes, projeto, ModoSistema.LIVRE, semPagina);
        verify(acoes).save(argThat(AbordagemAdiada::recuperavel));
        verify(lance, never()).avisarFalha(any(), any());
        doThrow(semPagina).when(lance).sugerir(projeto);
        assertThrows(MarketplaceAdapterException.class, () -> fabrica.criar(projeto, ModoSistema.LIVRE));
        verify(lance).avisarFalha(eq(projeto), contains("Pagina de lance indisponivel"));
        verify(acoes).save(argThat(a -> !AbordagemAdiada.recuperavel(a)));
        assertEquals(AbordagemAdiada.LIMITE_LOCAL, AbordagemAdiada.motivo(new LimiteDiarioLocalException("limite")));
    }

    @Test
    void prompt99MantemValorForaDoTexto() {
        var projeto = Projeto.builder().plataforma(PlataformaFreela.FREELAS_99).titulo("Site").build();
        String prompt = AvaliadorIaPromptFactory.gerarTextoProposta(projeto, "R$ 900", "", "");
        assertTrue(prompt.contains("99Freelas: NÃO mencione preço"));
        assertFalse(prompt.contains("R$ 900"));
    }
}
