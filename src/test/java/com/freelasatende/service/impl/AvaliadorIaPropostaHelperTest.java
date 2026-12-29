package com.freelasatende.service.impl;

import com.freelasatende.config.IaConfig;
import com.freelasatende.model.dto.QualidadeRascunhoDTO;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.service.interfaceServico.IaProvider;
import com.freelasatende.service.interfaceServico.QualidadeRascunhoService;
import com.freelasatende.util.IaSafetyPolicy;
import org.junit.jupiter.api.BeforeEach;
import static com.freelasatende.util.TomLance99Test.REAL;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.util.TomLance99;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class AvaliadorIaPropostaHelperTest {

    private static final String COMPLETA = "Integro o gateway de pagamento ao checkout da sua loja. "
        + "Vou conferir o valor de cada pedido antes de confirmar a cobrança pelo webhook. "
        + "Também testo recusas e notificações duplicadas no ambiente de homologação.";
    private static final String CORTADA = COMPLETA + " Você já definiu qual gateway";
    private static final String SEM_PONTUACAO = "Vou integrar o gateway e conferir o valor de cada pedido";

    private final IaProvider ia = mock(IaProvider.class);
    private final QualidadeRascunhoService qualidade = mock(QualidadeRascunhoService.class);
    private final IaConfig config = new IaConfig();

    @BeforeEach
    void configurar() {
        config.setMaxRetries(1);
        when(qualidade.avaliar(anyString())).thenReturn(
            QualidadeRascunhoDTO.builder().decisaoRecomendada("APROVAR").build());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Faço a integração. Você já definiu qual gateway|Faço a integração.",
        "Faço a integração. Preciso falar com o Sr. responsável pelo|Faço a integração.",
        "Faço a integração. Valor total: R$ 1.500,00|Faço a integração. Valor total: R$ 1.500,00",
        "Faço a integração. Você já definiu o gateway?|Faço a integração. Você já definiu o gateway?",
        "Uso a versão 3.5 do Spring. Começo pelo item 1.2|Uso a versão 3.5 do Spring.",
        "Começo hoje (com testes.) Depois|Começo hoje (com testes.)",
        "Sem nenhuma frase terminada|''"
    })
    void preservaAteAUltimaFraseCompleta(String entrada, String esperado) {
        assertEquals(esperado, AvaliadorIaPropostaHelper.semFraseCortada(entrada));
    }

    @Test
    void removeFraseCortadaSemPedirNovaProposta() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(CORTADA);

        assertEquals(COMPLETA, gerar());
        verificarPrompts(1);
    }

    @Test
    void preservaPropostaCompleta() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(COMPLETA);

        assertEquals(COMPLETA, gerar());
        verificarPrompts(1);
    }

    @Test
    void informaAusenciaDeFraseCompletaNaSegundaTentativa() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(SEM_PONTUACAO, COMPLETA);

        assertEquals(COMPLETA, gerar());
        assertTrue(verificarPrompts(2).get(1).contains("sem nenhuma frase completa"));
    }

    @Test
    void repassaSinaisEUsaReservaSemFraseCortadaAposTresReprovacoes() throws Exception {
        when(qualidade.avaliar(anyString())).thenReturn(QualidadeRascunhoDTO.builder()
            .decisaoRecomendada("REVISAR").sinais(List.of("generico")).build());
        when(ia.enviar(anyString(), anyInt())).thenReturn(CORTADA);

        assertEquals(COMPLETA, gerar());
        assertTrue(verificarPrompts(3).get(1).contains("generico"));
        verify(qualidade, times(3)).avaliar(COMPLETA);
    }

    @Test
    void priorizaReservaCompletaQuandoAsTentativasSeguintesNaoTemPontuacao() throws Exception {
        when(qualidade.avaliar(anyString())).thenReturn(QualidadeRascunhoDTO.builder()
            .decisaoRecomendada("REVISAR").build());
        when(ia.enviar(anyString(), anyInt())).thenReturn(CORTADA, SEM_PONTUACAO, SEM_PONTUACAO);

        assertEquals(COMPLETA, gerar());
        verificarPrompts(3);
    }

    @Test
    void usaTextoSemPontuacaoComoReserva() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(SEM_PONTUACAO);

        assertEquals(SEM_PONTUACAO, gerar());
        verificarPrompts(3);
    }

    @Test
    void lancaExcecaoQuandoTodasAsRespostasEstaoEmBranco() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(" ");

        assertThrows(IllegalStateException.class, this::gerar);
        verificarPrompts(3);
    }

    @Test
    void pedeCorrecaoDeCaracteresChineses() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(COMPLETA + " 支付.", COMPLETA);

        assertEquals(COMPLETA, gerar());
        assertTrue(verificarPrompts(2).get(1).contains("CJK"));
    }

    @Test
    void textoBloqueadoPorCanalExternoExplicaOQueTrocar() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(COMPLETA + " Integro também o WhatsApp.", COMPLETA);

        assertEquals(COMPLETA, gerar());
        String correcao = verificarPrompts(2).get(1);
        assertTrue(correcao.contains("bloqueado pela politica de seguranca"));
        assertTrue(correcao.contains("diga \"aplicativo de mensagens\""));
        assertTrue(correcao.contains("\"100%\""));
    }

    @Test
    void exemplosDoPromptPassamNaTravaDeContato() {
        String prompt = AvaliadorIaPromptFactory.gerarTextoProposta(
            Projeto.builder().titulo("Site").descricao("Vitrine").build(), "", "", "");

        assertTrue(prompt.contains("NUNCA escreva nome de aplicativo de mensagem"));
        prompt.lines().map(String::strip).filter(linha -> linha.startsWith("\""))
            .forEach(exemplo -> assertFalse(IaSafetyPolicy.containsUnsafeContent(exemplo), exemplo));
    }

    private String gerar() throws Exception {
        return AvaliadorIaPropostaHelper.gerarTextoValido(ia, config, new IaSafetyPolicy(), qualidade, null, "base");
    }

    private List<String> verificarPrompts(int chamadas) throws Exception {
        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(ia, times(chamadas)).enviar(prompts.capture(), anyInt());
        assertEquals("base", prompts.getAllValues().get(0));
        return prompts.getAllValues();
    }

    private String gerar99() throws Exception {
        return AvaliadorIaPropostaHelper.gerarTextoValido(ia, config, new IaSafetyPolicy(), qualidade,
            Projeto.builder().plataforma(PlataformaFreela.FREELAS_99).build(), "base");
    }

    @Test
    void aceitaSemPrecoNo99() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(REAL);
        assertEquals(REAL, gerar99());
        verificarPrompts(1);
        String texto = TomLance99.semTermosDoProjeto(REAL);
        verify(qualidade).avaliar(texto);
        assertFalse(new QualidadeRascunhoServiceImpl().avaliar(texto).bloqueante());
    }

    @Test
    void exigePrecoForaDo99() throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(REAL, COMPLETA);
        assertEquals(COMPLETA, gerar());
        verificarPrompts(2);
    }

    @ParameterizedTest
    @CsvSource({"Esta mensagem automática confirma o pedido.,mensagem automatica",
        "Sou um assistente automatizado e posso ajudar no projeto.,automatizado"})
    void corrigeTom(String texto, String motivo) throws Exception {
        when(ia.enviar(anyString(), anyInt())).thenReturn(texto, REAL);
        assertEquals(REAL, gerar99());
        String prompt = verificarPrompts(2).get(1);
        assertTrue(prompt.contains(motivo));
        assertTrue(prompt.contains("prazo diferente do informado"));
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void prefereReservaEnviavel(boolean primeira) throws Exception {
        String ruim = "Mensagem automática para confirmar o pedido.";
        when(qualidade.avaliar(anyString())).thenReturn(QualidadeRascunhoDTO.builder().decisaoRecomendada("REVISAR").build());
        when(ia.enviar(anyString(), anyInt())).thenReturn(primeira ? REAL : ruim, primeira ? ruim : REAL, ruim);
        assertEquals(REAL, gerar99());
        verificarPrompts(3);
    }
}
