package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EscopoAtendimentoGuardTest {

    @Test
    void bloqueiaCampanhaMensalDeAdsMesmoQuandoMencionaSite() {
        assertBloqueado(
            "Gestao mensal de Meta Ads",
            "Preciso de campanhas mensais de ads para aumentar o trafego do meu site."
        );
    }

    @Test
    void bloqueiaCriacaoDeMotionDesign() {
        assertBloqueado(
            "Motion designer para criativos",
            "Criacao de motion design e animacao para redes sociais usando After Effects."
        );
    }

    @Test
    void bloqueiaAberturaDeCnpj() {
        assertBloqueado(
            "Abertura de CNPJ",
            "Preciso abrir CNPJ e fazer regularizacao fiscal da empresa."
        );
    }

    @Test
    void permiteLandingPageExplicitamenteTecnicaParaCampanha() {
        assertTrue(EscopoAtendimentoGuard.motivoBloqueio(projeto(
            "Criar landing page para campanha de Meta Ads",
            "Preciso desenvolver landing page responsiva com formulario e integracao web."
        )).isEmpty());
    }

    @Test
    void permiteSistemaVeterinarioQueSoCitaLogotipoNoPdf() {
        assertPermitido(
            "Sistema web para cadastro veterinário e emissão de laudos | Projeto",
            "Exportação do laudo diagramado em PDF com meu logotipo. Portfólio de sistemas parecidos."
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Automação WhatsApp + IA (OCR) + Google Sheets",
        "Aplicativo Android de entregas com localização em tempo real",
        "Criação de Landingpage para uma escola",
        "Desenvolvimento de Loja Virtual Completa",
        "Desenvolvimento de plugin para navegador",
        "Bot de scraping para extrair catálogo de produtos",
        "Script Python com Whisper para transcrever vídeos do Google Drive",
        "Automatização de rotinas com IA",
        "Dashboard de vendas",
        "Sistema automatizado de produção de vídeos para YouTube",
        "Preciso de um profissional para criação de uma landing",
        "Páginas em WordPress",
        "Finalizar site de e-commerce em WordPress e WooCommerce"
    })
    void tituloDeDesenvolvimentoVencePalavraSoltaNaDescricao(String titulo) {
        assertPermitido(titulo, "Tenho logotipo e banner, uso Meta Ads e preciso de transcricao dos audios.");
    }

    @ParameterizedTest
    @CsvSource({
        "Video de apresentação do sistema, design",
        "Vídeo institucional para site, design",
        "Produção de vídeo promocional do aplicativo, design",
        "Banner e logotipo para site, design",
        "Design para site, design",
        "Gestor de tráfego Meta Ads para loja virtual, marketing",
        "Tradução de site para inglês, tradução",
        "Avatar falante para série de histórias, design"
    })
    void tituloForaDoFocoContinuaBloqueado(String titulo, String motivo) {
        String bloqueio = EscopoAtendimentoGuard.motivoBloqueio(projeto(titulo, "Prazo de dez dias.")).orElseThrow();
        assertTrue(bloqueio.startsWith("fora do foco técnico: " + motivo), bloqueio);
    }

    @Test
    void siteComoDestinoDoBannerNaoIndicaDesenvolvimento() {
        assertBloqueado("Design para site", "Criar um banner");
    }

    @Test
    void servicoContabilContinuaBloqueadoMesmoComSistemaNoTitulo() {
        assertBloqueado("Sistema e contador para empresa", "Preciso de servico contabil mensal.");
    }

    @Test
    void projetoSemTituloContinuaAvaliadoPelaDescricao() {
        assertBloqueado(null, "Criar logotipo da empresa.");
    }

    private void assertPermitido(String titulo, String descricao) {
        assertEquals(Optional.empty(), EscopoAtendimentoGuard.motivoBloqueio(projeto(titulo, descricao)));
    }

    private void assertBloqueado(String titulo, String descricao) {
        assertTrue(EscopoAtendimentoGuard.motivoBloqueio(projeto(titulo, descricao)).isPresent());
    }

    private Projeto projeto(String titulo, String descricao) {
        return Projeto.builder()
            .id(1L)
            .titulo(titulo)
            .descricao(descricao)
            .categoria("Web, Mobile & Software")
            .build();
    }
}
