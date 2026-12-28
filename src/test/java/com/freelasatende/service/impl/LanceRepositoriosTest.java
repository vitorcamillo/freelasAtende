package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Interacao;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.model.enums.TipoServico;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.repository.PrecoReferenciaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.model.enums.PlataformaFreela.WORKANA;
import static org.junit.jupiter.api.Assertions.*;

/** Consultas do lance executadas no banco, com o mesmo JSON que a acao grava. */
@DataJpaTest
@ActiveProfiles("test")
class LanceRepositoriosTest {
    @Autowired private AcaoPendenteRepository acoes;
    @Autowired private InteracaoRepository interacoes;
    @Autowired private PrecoReferenciaRepository precos;
    private final LocalDateTime agora = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

    private AcaoPendente acao(long projeto, PlataformaFreela plataforma, StatusAcaoPendente status,
                              Integer prazo, int horas) throws Exception {
        String json = new ObjectMapper().writeValueAsString(PropostaPayload.builder().projetoId(projeto)
            .mensagem("Texto").prazoDias(prazo).tipoServico(TipoServico.SITE).build());
        return acoes.saveAndFlush(AcaoPendente.builder().plataforma(plataforma).projetoId(projeto)
            .tipo(TipoAcaoPendente.ENVIAR_PROPOSTA).status(status).modoOrigem(ModoSistema.REGULAR)
            .tituloProjeto("Loja").resumo("Lance").payloadJson(json)
            .dataCriacao(agora.minusHours(horas)).dataAtualizacao(agora.minusHours(horas)).build());
    }

    @Test
    void contaERevisaSoLancesEnviadosNo99UmaUnicaVez() throws Exception {
        var lance = acao(1, FREELAS_99, StatusAcaoPendente.EXECUTADA, 7, 30);
        acao(2, FREELAS_99, StatusAcaoPendente.EXECUTADA, null, 30);
        acao(3, FREELAS_99, StatusAcaoPendente.PENDENTE, 7, 30);
        acao(4, WORKANA, StatusAcaoPendente.EXECUTADA, 7, 30);
        acao(5, FREELAS_99, StatusAcaoPendente.EXECUTADA, 7, 2);
        assertEquals(0, acoes.contarLancesExecutados(FREELAS_99), "envio simulado nao conta");
        interacao(TipoInteracao.PROPOSTA_ENVIADA);
        interacao(TipoInteracao.PROPOSTA_ENVIADA);
        assertEquals(1, acoes.contarLancesExecutados(FREELAS_99));
        assertEquals(List.of(lance.getId()), paraRevisar());
        assertEquals(1, acoes.reivindicarRevisaoDoLance(lance.getId(), agora));
        assertEquals(0, acoes.reivindicarRevisaoDoLance(lance.getId(), agora));
        assertTrue(paraRevisar().isEmpty());
        acoes.liberarRevisaoDoLance(lance.getId());
        assertEquals(1, paraRevisar().size());
    }

    @Test
    void outroErroNaoEscondeOPadraoSuspeito() throws Exception {
        var suspeito = acao(1, FREELAS_99, StatusAcaoPendente.ERRO, 7, 3);
        suspeito.setObservacaoUsuario("Nao enviada: 99Freelas pediu confirmacao de Padrao Suspeito.");
        acoes.saveAndFlush(suspeito);
        acao(2, FREELAS_99, StatusAcaoPendente.ERRO, 7, 1);
        assertTrue(suspeitoDesde(24));
        assertFalse(suspeitoDesde(2));
    }

    private boolean suspeitoDesde(int horas) {
        return acoes.existsByPlataformaAndTipoAndStatusAndDataAtualizacaoAfterAndObservacaoUsuarioContainingIgnoreCase(
            FREELAS_99, TipoAcaoPendente.ENVIAR_PROPOSTA, StatusAcaoPendente.ERRO, agora.minusHours(horas), "padrao suspeito");
    }

    private List<Long> paraRevisar() {
        return acoes.buscarLancesParaRevisar(FREELAS_99, agora.minusHours(72), agora.minusHours(24),
            PageRequest.of(0, 100)).stream().map(AcaoPendente::getId).toList();
    }

    @Test
    void respostaDoClienteNaoSeConfundeComMensagemNossa() {
        interacao(TipoInteracao.PROPOSTA_ENVIADA);
        assertFalse(respondeu());
        interacao(TipoInteracao.MENSAGEM_RECEBIDA);
        assertTrue(respondeu());
        assertTrue(interacoes.existsByPlataformaAndTipoAndDataAfterAndConteudoContaining(
            FREELAS_99, TipoInteracao.PROPOSTA_ENVIADA, agora.minusHours(1), "x"));
    }

    private void interacao(TipoInteracao tipo) {
        interacoes.saveAndFlush(Interacao.builder().plataforma(FREELAS_99).projetoId(1L)
            .projetoTitulo("Loja").tipo(tipo).conteudo("x").data(agora).build());
    }

    private boolean respondeu() {
        return interacoes.existsByPlataformaAndProjetoIdAndTipo(FREELAS_99, 1L, TipoInteracao.MENSAGEM_RECEBIDA);
    }

    @Test
    void gravaEAtualizaPrecoSemSobrescreverOutraExecucao() {
        precos.inserir("SITE", new BigDecimal("800.00"), 10, agora);
        assertEquals(0, precos.atualizarSeInalterado(TipoServico.SITE, BigDecimal.TEN, 11, agora, agora.minusDays(1)));
        assertEquals(1, precos.atualizarSeInalterado(TipoServico.SITE, new BigDecimal("850"), 11, agora.plusDays(7), agora));
        assertEquals(1, precos.count());
    }
}
