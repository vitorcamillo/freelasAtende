package com.freelasatende.util;

import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.TipoAcaoPendente;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

public class TomLance99Test {
    public static final String REAL = "O cálculo automático das partes corporais gerando gráficos na hora exige precisão nos dados pra evitar inconsistências nas análises. "
        + "Estruturo essa lógica com Python ou Spring Boot, garantindo que o painel responda rapidamente às suas entradas. "
        + "A privacidade via links controlados eu trato com autenticação segura e validação rigorosa de acesso antes de liberar qualquer informação. "
        + "Tenho disponibilidade imediata pra iniciar. Você já tem as regras exatas de geração do texto da essência ou prefere que eu ajude a definir essa estrutura inicial?";

    @ParameterizedTest
    @ValueSource(strings = {"sistema", "SISTEMAS", "teste", "testes", "validação", "VALIDACOES", "validações",
        "automatico", "automática", "automáticos", "automaticas", "automatizado", "automatizadas", "automaticamente"})
    void neutraliza(String termo) {
        assertEquals("x, ecossistema!", TomLance99.semTermosDoProjeto(termo + ", ecossistema!"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Mensagem gerada automaticamente pelo sistema.", "Sou um sistema automatizado",
        "Esta mensagem foi gerada por um sistema automatizado",
        "Mensagem gerada de forma automática", "Mensagem enviada por robô automatizado",
        "Esta mensagem é totalmente automática", "Esta mensagem está sendo enviada automaticamente",
        "Sou um assistente virtual automatizado", "Mensagem enviada por um robô automatizado",
        "Mensagem gerada de modo automático", "Mensagem gerada de maneira automática",
        "Esta é uma mensagem de teste", "gerei automaticamente esta proposta", "Resposta que foi aqui automatizada",
        "Texto de validação", "Lance do sistema", "Oferta enviada pelo sistema", "Aqui é um teste", "Isto é automático"})
    void preserva(String texto) {
        assertEquals(texto.replace("automaticamente", "automatico"), TomLance99.semTermosDoProjeto(texto));
    }

    @Test
    void escopo() {
        assertEquals(REAL.replace("automático", "x").replace("validação", "x"), TomLance99.semTermosDoProjeto(REAL));
        assertEquals("relatório gerado x", TomLance99.semTermosDoProjeto("relatório gerado automaticamente"));
        assertEquals("Proposta. Cálculo x", TomLance99.semTermosDoProjeto("Proposta. Cálculo automático"));
        assertEquals("Isso é totalmente x com Python", TomLance99.semTermosDoProjeto("Isso é totalmente automatizado com Python"));
        assertEquals("O painel gera o texto de forma x",
            TomLance99.semTermosDoProjeto("O painel gera o texto de forma automática"));
        assertSame(REAL, TomLance99.paraAvaliar(PlataformaFreela.WORKANA, TipoAcaoPendente.ENVIAR_PROPOSTA, REAL));
        assertSame(REAL, TomLance99.paraAvaliar(PlataformaFreela.FREELAS_99, TipoAcaoPendente.RESPONDER_CONVERSA, REAL));
        assertNull(TomLance99.paraAvaliar(PlataformaFreela.FREELAS_99, TipoAcaoPendente.ENVIAR_PROPOSTA, null));
    }
}
