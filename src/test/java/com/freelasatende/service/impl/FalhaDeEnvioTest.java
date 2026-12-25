package com.freelasatende.service.impl;

import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.service.interfaceServico.IaProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O que cada falha diz sobre a mensagem: se pode voltar para a fila ou se pode ja ter chegado. */
class FalhaDeEnvioTest {

    @ParameterizedTest
    @EnumSource(value = MarketplaceAdapterErrorType.class,
        names = {"FALHA_REDE", "FALHA_AUTENTICACAO", "LIMITE_CONEXOES"})
    @DisplayName("Falha antes do envio volta para a fila, mesmo embrulhada em outra excecao")
    void falhaAntesDoEnvioERecuperavel(MarketplaceAdapterErrorType tipo) {
        RuntimeException embrulhada = new IllegalStateException("falha ao executar", erro(tipo, "sem resposta"));

        assertTrue(FalhaDeEnvio.recuperavel(embrulhada));
        assertTrue(FalhaDeEnvio.nadaSaiu(embrulhada));
        assertFalse(FalhaDeEnvio.incerto(embrulhada));
    }

    @Test
    @DisplayName("Envio incerto nunca e recuperavel, nem quando a causa parece falha de rede ou de sessao")
    void envioIncertoNuncaVoltaParaAFila() {
        MarketplaceAdapterException incerto = new MarketplaceAdapterException(PlataformaFreela.WORKANA,
            MarketplaceAdapterErrorType.ENVIO_INCERTO, "Workana nao respondeu: HTTP 401 Read timed out",
            erro(MarketplaceAdapterErrorType.FALHA_REDE, "Read timed out"));

        assertTrue(FalhaDeEnvio.incerto(incerto));
        assertFalse(FalhaDeEnvio.recuperavel(incerto));
        assertFalse(FalhaDeEnvio.nadaSaiu(incerto));
        assertNull(AbordagemAdiada.motivo(incerto));
    }

    @ParameterizedTest
    @EnumSource(value = MarketplaceAdapterErrorType.class,
        names = {"PLATAFORMA_NAO_SUPORTADA", "OPERACAO_INDISPONIVEL", "CONVERSA_INACESSIVEL"})
    @DisplayName("Operacao recusada pela plataforma nao gasta conexao, mas tambem nao adianta repetir")
    void operacaoRecusadaNaoSaiuNemVolta(MarketplaceAdapterErrorType tipo) {
        assertTrue(FalhaDeEnvio.nadaSaiu(erro(tipo, "recusada")));
        assertFalse(FalhaDeEnvio.recuperavel(erro(tipo, "recusada")));
        assertNull(AbordagemAdiada.motivo(erro(tipo, "recusada")));
    }

    @Test
    @DisplayName("Recusa HTTP 403 no envio conta como sessao, e HTTP 500 nao")
    void recusaDeAcessoContaComoSessao() {
        assertTrue(FalhaDeEnvio.sessao(erro(MarketplaceAdapterErrorType.FALHA_ENVIO, "Workana HTTP 403 ao enviar")));
        assertFalse(FalhaDeEnvio.sessao(erro(MarketplaceAdapterErrorType.FALHA_ENVIO, "Workana HTTP 500 ao enviar")));
        assertEquals(AbordagemAdiada.SEM_SESSAO,
            AbordagemAdiada.motivo(erro(MarketplaceAdapterErrorType.FALHA_AUTENTICACAO, "login")));
        assertEquals(AbordagemAdiada.SEM_REDE,
            AbordagemAdiada.motivo(erro(MarketplaceAdapterErrorType.FALHA_REDE, "Connection refused")));
    }

    @Test
    @DisplayName("Conta de IA recusada nao e confundida com sessao expirada do marketplace")
    void falhaDaIaNaoESessaoDoMarketplace() {
        IaIndisponivelException ia = new IaIndisponivelException("IA temporariamente indisponivel",
            new IaProvider.IaProviderException("CODEX_AUTH_INVALIDA: HTTP 401", 401, false));

        assertFalse(MarketplaceSessionFailure.isSessaoMarketplaceInvalida(ia));
        assertTrue(MarketplaceSessionFailure.isSessaoMarketplaceInvalida(
            new IllegalStateException("99Freelas HTTP 401")));
    }

    private static MarketplaceAdapterException erro(MarketplaceAdapterErrorType tipo, String mensagem) {
        return new MarketplaceAdapterException(PlataformaFreela.WORKANA, tipo, mensagem);
    }
}
