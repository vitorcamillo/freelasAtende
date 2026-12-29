package com.freelasatende.service.impl;

import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.repository.MensagemClienteRegistroRepository;
import com.freelasatende.util.IaSafetyPolicy;
import org.junit.jupiter.api.Test;

import static com.freelasatende.util.TomLance99Test.REAL;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class AutoAtendimentoActionHooksLance99Test {
    @Test
    void permiteProjeto807661ApenasNo99() {
        var policy = new IaSafetyPolicy();
        var guard = new MensagemClienteGuardServiceImpl(mock(MensagemClienteRegistroRepository.class), policy);
        var hooks = new AutoAtendimentoActionHooks(null, null, null, null, policy, null, guard,
            new QualidadeRascunhoServiceImpl(), null, false, false, false);
        hooks.validarConteudoSeguroParaEnvio(PlataformaFreela.FREELAS_99, 807661L, null,
            TipoAcaoPendente.ENVIAR_PROPOSTA, REAL, "proposta");
        assertThrows(IllegalStateException.class, () -> hooks.validarConteudoSeguroParaEnvio(
            PlataformaFreela.WORKANA, 807661L, null, TipoAcaoPendente.ENVIAR_PROPOSTA, REAL, "proposta"));
    }
}
