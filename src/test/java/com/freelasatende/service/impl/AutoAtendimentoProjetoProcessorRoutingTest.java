package com.freelasatende.service.impl;

import com.freelasatende.model.dto.AvaliacaoResultado;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.repository.ProjetoRepository;
import com.freelasatende.service.interfaceServico.AvaliadorIaService;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.service.interfaceServico.MarketplaceCapabilities;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AutoAtendimentoProjetoProcessorRoutingTest {

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void escolhaDoLance99(boolean ativo) throws Exception {
        var plataforma = PlataformaFreela.FREELAS_99;
        var adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(plataforma);
        when(adapter.capabilities()).thenReturn(new MarketplaceCapabilities(
            true, true, true, true, false, false, false));
        var avaliador = mock(AvaliadorIaService.class);
        when(avaliador.avaliarProjeto(any())).thenReturn(AvaliacaoResultado.builder().capaz(true).build());
        var hooks = mock(AutoAtendimentoProjetoProcessor.Hooks.class);
        var projeto = Projeto.builder().id(plataforma.idInterno(20L)).idExterno(20L)
            .plataforma(plataforma).titulo("Site").foiProcessado(false).build();
        when(hooks.enriquecerProjeto(projeto)).thenReturn(projeto);
        when(hooks.usarLance(plataforma)).thenReturn(ativo);

        processor(adapter, avaliador, hooks).processarProjetoInterno(projeto, ModoSistema.REGULAR, false);

        verify(hooks, org.mockito.Mockito.times(ativo ? 1 : 0)).criarPropostaProjeto(projeto, ModoSistema.REGULAR);
        verify(hooks, org.mockito.Mockito.times(ativo ? 0 : 1)).criarAbordagemInicialProjeto(projeto, ModoSistema.REGULAR);
    }

    @Test
    void plataformaSemPerguntaMasComPropostaVaiDiretoParaCandidaturaPendente() throws Exception {
        MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(PlataformaFreela.UPWORK);
        when(adapter.capabilities()).thenReturn(new MarketplaceCapabilities(
            true, true, false, true, false, false, false
        ));
        AvaliadorIaService avaliador = mock(AvaliadorIaService.class);
        when(avaliador.avaliarProjeto(org.mockito.ArgumentMatchers.any())).thenReturn(
            AvaliacaoResultado.builder().capaz(true).build()
        );
        AutoAtendimentoProjetoProcessor.Hooks hooks = mock(AutoAtendimentoProjetoProcessor.Hooks.class);
        Projeto projeto = Projeto.builder().id(PlataformaFreela.UPWORK.idInterno(10L)).idExterno(10L)
            .plataforma(PlataformaFreela.UPWORK).titulo("API Python").foiProcessado(false).build();
        when(hooks.enriquecerProjeto(projeto)).thenReturn(projeto);
        AutoAtendimentoProjetoProcessor processor = processor(adapter, avaliador, hooks);

        processor.processarProjetoInterno(projeto, ModoSistema.REGULAR, false);

        verify(hooks).criarPropostaProjeto(projeto, ModoSistema.REGULAR);
        verify(hooks, never()).criarAbordagemInicialProjeto(projeto, ModoSistema.REGULAR);
    }

    @Test
    void plataformaComPerguntaMantemAbordagemInicial() throws Exception {
        MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(PlataformaFreela.WORKANA);
        when(adapter.capabilities()).thenReturn(new MarketplaceCapabilities(
            true, true, true, true, false, false, false
        ));
        AvaliadorIaService avaliador = mock(AvaliadorIaService.class);
        when(avaliador.avaliarProjeto(org.mockito.ArgumentMatchers.any())).thenReturn(
            AvaliacaoResultado.builder().capaz(true).build()
        );
        AutoAtendimentoProjetoProcessor.Hooks hooks = mock(AutoAtendimentoProjetoProcessor.Hooks.class);
        Projeto projeto = Projeto.builder().id(PlataformaFreela.WORKANA.idInterno(20L)).idExterno(20L)
            .plataforma(PlataformaFreela.WORKANA).titulo("Landing page").foiProcessado(false).build();
        when(hooks.enriquecerProjeto(projeto)).thenReturn(projeto);
        AutoAtendimentoProjetoProcessor processor = processor(adapter, avaliador, hooks);

        processor.processarProjetoInterno(projeto, ModoSistema.REGULAR, false);

        verify(hooks).criarAbordagemInicialProjeto(projeto, ModoSistema.REGULAR);
        verify(hooks, never()).criarPropostaProjeto(projeto, ModoSistema.REGULAR);
    }

    @Test
    void falhaRecenteDeSessaoWorkanaPausaAvaliacaoTambemEmEnsinamento() throws Exception {
        MarketplaceAdapter adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(PlataformaFreela.WORKANA);
        when(adapter.capabilities()).thenReturn(new MarketplaceCapabilities(
            true, true, true, true, false, false, false
        ));
        AvaliadorIaService avaliador = mock(AvaliadorIaService.class);
        AutoAtendimentoProjetoProcessor.Hooks hooks = mock(AutoAtendimentoProjetoProcessor.Hooks.class);
        AcaoPendenteRepository acoes = mock(AcaoPendenteRepository.class);
        AcaoPendente falha = AcaoPendente.builder()
            .plataforma(PlataformaFreela.WORKANA)
            .tipo(TipoAcaoPendente.ENVIAR_PERGUNTA)
            .status(StatusAcaoPendente.ERRO)
            .resumo("Abordagem inicial automatica | Oi")
            .observacaoUsuario("Envio automatico nao executado por falha de sessao/autorizacao do marketplace. ")
            .dataAtualizacao(LocalDateTime.now().minusMinutes(5))
            .build();
        when(acoes.findFirstByPlataformaAndTipoAndStatusOrderByDataAtualizacaoDesc(
            PlataformaFreela.WORKANA, TipoAcaoPendente.ENVIAR_PERGUNTA, StatusAcaoPendente.ERRO
        )).thenReturn(Optional.of(falha));
        Projeto projeto = Projeto.builder().id(PlataformaFreela.WORKANA.idInterno(30L)).idExterno(30L)
            .plataforma(PlataformaFreela.WORKANA).titulo("Site").foiProcessado(false).build();
        AutoAtendimentoProjetoProcessor processor = new AutoAtendimentoProjetoProcessor(
            avaliador,
            new MarketplaceAdapterRegistry(List.of(adapter), adapter.plataforma().key()),
            mock(ProjetoRepository.class),
            mock(InteracaoRepository.class),
            acoes,
            mock(GerenciadorConexoesService.class),
            new OperationalSafetyPolicy(),
            mock(SystemHealthTracker.class),
            hooks,
            true,
            false
        );

        processor.processarProjetoInterno(projeto, ModoSistema.ENSINAMENTO, false);

        verify(avaliador, never()).avaliarProjeto(any());
        verify(hooks, never()).criarAbordagemInicialProjeto(any(), any());
    }

    @Test
    void lancePausadoInterrompeAntesDaAvaliacao() throws Exception {
        var plataforma = PlataformaFreela.FREELAS_99;
        var adapter = mock(MarketplaceAdapter.class);
        when(adapter.plataforma()).thenReturn(plataforma);
        when(adapter.capabilities()).thenReturn(MarketplaceCapabilities.completa());
        var avaliador = mock(AvaliadorIaService.class);
        var hooks = mock(AutoAtendimentoProjetoProcessor.Hooks.class);
        when(hooks.lancePausado(plataforma)).thenReturn(true);
        var projeto = Projeto.builder().id(plataforma.idInterno(20L)).idExterno(20L)
            .plataforma(plataforma).titulo("Site").foiProcessado(false).build();
        when(hooks.enriquecerProjeto(projeto)).thenReturn(projeto);

        processor(adapter, avaliador, hooks, true).processarProjetoInterno(projeto, ModoSistema.REGULAR, false);

        verify(hooks).lancePausado(plataforma);
        verifyNoInteractions(avaliador);
        verify(hooks, never()).criarPropostaProjeto(any(), any());
        verify(hooks, never()).criarAbordagemInicialProjeto(any(), any());
        verify(hooks, never()).registrarInteracao(any(), any(), any(), any());
    }

    private AutoAtendimentoProjetoProcessor processor(
        MarketplaceAdapter adapter,
        AvaliadorIaService avaliador,
        AutoAtendimentoProjetoProcessor.Hooks hooks
    ) {
        return processor(adapter, avaliador, hooks, false);
    }

    private AutoAtendimentoProjetoProcessor processor(
        MarketplaceAdapter adapter,
        AvaliadorIaService avaliador,
        AutoAtendimentoProjetoProcessor.Hooks hooks,
        boolean realWriteEnabled
    ) {
        var conexoes = mock(GerenciadorConexoesService.class);
        when(conexoes.temConexoesDisponiveis()).thenReturn(true);
        return new AutoAtendimentoProjetoProcessor(
            avaliador,
            new MarketplaceAdapterRegistry(List.of(adapter), adapter.plataforma().key()),
            mock(ProjetoRepository.class),
            mock(InteracaoRepository.class),
            mock(AcaoPendenteRepository.class),
            conexoes,
            new OperationalSafetyPolicy(),
            mock(SystemHealthTracker.class),
            hooks,
            realWriteEnabled,
            false
        );
    }
}
