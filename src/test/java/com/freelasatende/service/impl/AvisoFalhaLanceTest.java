package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.repository.ProjetoRepository;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.model.enums.PlataformaFreela.UPWORK;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AvisoFalhaLanceTest {
    private final Lance99Service lance99 = mock(Lance99Service.class);
    private final AutoAtendimentoProjetoHandler.Hooks hooks = mock(AutoAtendimentoProjetoHandler.Hooks.class);

    private Projeto enviar(PlataformaFreela plataforma, RuntimeException erro) throws Exception {
        var adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(plataforma);
        when(lance99.ativo(FREELAS_99)).thenReturn(true);
        when(lance99.temReservaParaEnvio()).thenReturn(true);
        var projeto = Projeto.builder().id(7L).idExterno(7L).plataforma(plataforma).titulo("Site").build();
        var acao = AcaoPendente.builder().plataforma(plataforma).projetoId(7L)
            .tipo(TipoAcaoPendente.ENVIAR_PROPOSTA).status(StatusAcaoPendente.PENDENTE).build();
        when(hooks.criarOuRecuperarAcaoProjeto(any(), any(), any(), any(), any(), any())).thenReturn(acao);
        if (erro != null) doThrow(erro).when(hooks).executarAcao(acao);
        new AutoAtendimentoProjetoHandler(new ObjectMapper(), RepositorioDeAcoesMock.semDisputa(),
            mock(ProjetoRepository.class), new OperationalSafetyPolicy(),
            new MarketplaceAdapterRegistry(List.of(adapter), plataforma.key()),
            mock(GerenciadorConexoesService.class), lance99, hooks, true, false)
            .tratarProposta(projeto, Proposta.builder().valorProposto(BigDecimal.TEN).mensagem("Texto")
                .prazoDias(3).build(), ModoSistema.ENSINAMENTO);
        return projeto;
    }

    @Test
    void falhaDefinitivaAvisaComOMotivo() throws Exception {
        var projeto = enviar(FREELAS_99, new MarketplaceAdapterException(FREELAS_99,
            MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL, "Pagina de lance indisponivel"));
        verify(lance99).avisarFalha(projeto, "Pagina de lance indisponivel");
    }

    @Test
    void falhaQueSeraTentadaDeNovoNaoAvisa() throws Exception {
        enviar(FREELAS_99, new MarketplaceAdapterException(FREELAS_99,
            MarketplaceAdapterErrorType.FALHA_REDE, "timeout"));
        verify(lance99, never()).avisarFalha(any(), any());
    }

    @Test
    void outraPlataformaNaoAvisa() throws Exception {
        enviar(UPWORK, new IllegalStateException("erro"));
        verify(lance99, never()).avisarFalha(any(), any());
    }

    @Test
    void envioCertoRegistraQueFoiAutomatico() throws Exception {
        enviar(FREELAS_99, null);
        verify(hooks).registrarInteracao(any(Projeto.class), eq(TipoInteracao.PROJETO_APROVADO),
            eq("Proposta enviada automaticamente"), eq(ModoSistema.ENSINAMENTO));
        verify(lance99, never()).avisarFalha(any(), any());
    }
}
