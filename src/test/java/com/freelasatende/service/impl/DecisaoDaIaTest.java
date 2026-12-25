package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.service.interfaceServico.IaProvider;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.freelasatende.service.impl.AvaliadorIaAvaliacaoHelper.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DecisaoDaIaTest {
    @Test
    void recusaAcentuadaEncerraCadeia() throws Exception {
        IaProvider provider = mock(IaProvider.class);
        String resposta = "NÃO - exige certificação";
        assertEquals(resposta, respostaComFallbackDeFormato(resposta, "projeto", provider));
        verifyNoInteractions(provider);
        assertEquals("exige certificação", interpretarRespostaAvaliacao(new Projeto(), resposta).motivoRecusa());
    }

    @Test
    void formatoConsistente() {
        assertFalse(decisaoUtil("SIMPLES"));
        assertFalse(decisaoUtil("SIM ou NÃO"));
        assertFalse(decisaoUtil("SIM - atende\nNAO - nao atende"));
        assertFalse(interpretarRespostaAvaliacao(new Projeto(), "SIMPLES").capaz());
        assertTrue(interpretarRespostaAvaliacao(new Projeto(), "Resposta: SIM - atende").capaz());
    }

    @Test
    void decisaoQueAbreARespostaNaoEDesfeitaPeloMotivo() {
        assertEquals(new DecisaoDaIa(true, "atende, prazo não: combinar depois"),
            DecisaoDaIa.extrair("SIM - atende, prazo não: combinar depois"));
        assertEquals(new DecisaoDaIa(false, "exige visita. Remoto? sim: só parte"),
            DecisaoDaIa.extrair("NÃO: exige visita. Remoto? sim: só parte"));
    }

    @Test
    void propostaEmCentavos() {
        Projeto projeto = new Projeto();
        projeto.setMediaProposta(new BigDecimal("333.33"));
        assertEquals(new BigDecimal("366.66"), AvaliadorIaRuntimeHelper.sugerirProposta(projeto).getValorProposto());
        projeto.setMediaProposta(new BigDecimal("10.05"));
        assertEquals(new BigDecimal("11.06"), AvaliadorIaRuntimeHelper.sugerirProposta(projeto).getValorProposto());
    }
}
