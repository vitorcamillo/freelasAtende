package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.AvaliadorIaService;
import com.freelasatende.util.RedatorSegredos;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class PropostaInicialFactory {
    private final AvaliadorIaService avaliadorIaService;
    private final Lance99Service lance99;
    private final AcaoPendenteRepository acoes;

    Proposta criar(Projeto projeto, ModoSistema modo) {
        boolean usarLance = lance99 != null && lance99.ativo(PlataformaProjetoHelper.plataformaOuPadrao(projeto));
        try {
            return criar(projeto, usarLance);
        } catch (RuntimeException e) {
            if (usarLance && AbordagemAdiada.adiarLance(acoes, projeto, modo, e)) {
                lance99.avisarFalha(projeto, RedatorSegredos.mensagemSegura(e));
            }
            throw e;
        }
    }

    private Proposta criar(Projeto projeto, boolean usarLance) {
        Proposta proposta = usarLance ? lance99.sugerir(projeto) : avaliadorIaService.sugerirProposta(projeto);
        if (proposta == null || proposta.getValorProposto() == null) {
            throw new IllegalStateException("IA nao gerou valor para a proposta");
        }
        proposta.setProjetoId(projeto.getId());
        if (proposta.getMensagem() == null || proposta.getMensagem().isBlank()) {
            proposta.setMensagem(avaliadorIaService.gerarTextoProposta(projeto, proposta));
        }
        if (proposta.getMensagem() == null || proposta.getMensagem().isBlank()) {
            if (usarLance) {
                throw new IllegalStateException("IA nao gerou texto para o lance");
            }
            proposta.setMensagem(com.freelasatende.util.AtendimentoTextos.abordagemInicial());
        }
        return proposta;
    }
}
