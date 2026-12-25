package com.freelasatende.service;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.StatusProjeto;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.repository.ProjetoRepository;
import com.freelasatende.service.impl.AutoAtendimentoServiceImpl;
import com.freelasatende.service.interfaceServico.IaProvider;
import com.freelasatende.service.impl.TelegramServiceImpl;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.service.interfaceServico.ScraperService;
import com.freelasatende.service.interfaceServico.UrlFetcherService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Com o avaliador real: IA fora do ar nao e decisao sobre o projeto. */
@SpringBootTest(properties = {
    "scheduling.enabled=false",
    "ia.memoria-arquivo=target/test-memoria-ia-fora-do-ar.json"
})
@ActiveProfiles("test")
class IaForaDoArNaoRecusaProjetoTest {

    /** Um projeto por teste: a avaliacao feita em um ficaria no cache do outro. */
    private static final AtomicLong SEQUENCIA = new AtomicLong(987_001L);
    private final long id = SEQUENCIA.incrementAndGet();

    @Autowired
    private AutoAtendimentoServiceImpl autoAtendimentoService;
    @Autowired
    private ProjetoRepository projetoRepository;
    @Autowired
    private InteracaoRepository interacaoRepository;
    @Autowired
    private AcaoPendenteRepository acaoPendenteRepository;
    @MockBean
    private IaProvider iaProvider;
    @MockBean
    private ScraperService scraperService;
    @MockBean
    private TelegramServiceImpl telegramService;
    @MockBean
    private GerenciadorConexoesService gerenciadorConexoesService;
    @MockBean
    private UrlFetcherService urlFetcherService;

    @BeforeEach
    void preparar() throws Exception {
        acaoPendenteRepository.deleteAll();
        interacaoRepository.deleteAll();
        projetoRepository.deleteAll();
        ReflectionTestUtils.setField(autoAtendimentoService, "realWriteEnabled", true);
        ReflectionTestUtils.setField(autoAtendimentoService, "realWriteSimulateEnabled", false);
        when(gerenciadorConexoesService.temConexoesDisponiveis()).thenReturn(true);
        when(gerenciadorConexoesService.reservarConexao()).thenReturn(true);
        when(scraperService.enviarPergunta(anyLong(), anyString())).thenReturn(true);
        when(urlFetcherService.buscarContextoDeUrls(anyString())).thenReturn("");
        when(iaProvider.getNome()).thenReturn("Codex");
        when(iaProvider.getModelo()).thenReturn("teste");
        doThrow(new IaProvider.IaProviderException("CODEX_CONTA_LIMITADA: limite de uso atingido", 429, false))
            .when(iaProvider).enviar(anyString(), anyInt());
    }

    @Test
    @DisplayName("Conta de IA no limite: o agendador fica sabendo e o projeto nao e recusado")
    void contaNoLimiteChegaAoAgendadorSemRecusarOProjeto() {
        RuntimeException erro = assertThrows(RuntimeException.class,
            () -> autoAtendimentoService.processarProjeto(projeto(), ModoSistema.LIVRE));

        assertTrue(cadeia(erro).contains("CODEX_CONTA_LIMITADA"), cadeia(erro));
        Projeto gravado = projetoRepository.findById(id).orElseThrow();
        assertNotEquals(StatusProjeto.IGNORADO, gravado.getStatus());
        assertNotEquals(Boolean.TRUE, gravado.getFoiProcessado());
        assertEquals(0, contar(TipoInteracao.PROJETO_IGNORADO));
        verify(scraperService, never()).enviarPergunta(anyLong(), anyString());
    }

    @Test
    @DisplayName("Quando a IA volta, o mesmo projeto e avaliado e abordado")
    void projetoEAvaliadoQuandoAIaVolta() throws Exception {
        for (int tentativa = 0; tentativa < 4; tentativa++) {
            assertThrows(RuntimeException.class,
                () -> autoAtendimentoService.processarProjeto(projeto(), ModoSistema.LIVRE));
            liberarReivindicacao();
        }
        assertEquals(1, contar(TipoInteracao.ERRO_SISTEMA), "A mesma indisponibilidade nao enche o historico");

        doReturn("SIM - projeto dentro do escopo").when(iaProvider).enviar(anyString(), anyInt());
        autoAtendimentoService.processarProjeto(projeto(), ModoSistema.LIVRE);

        verify(scraperService).enviarPergunta(anyLong(), anyString());
        assertEquals(Boolean.TRUE, projetoRepository.findById(id).orElseThrow().getFoiProcessado());
    }

    private Projeto projeto() {
        return Projeto.builder().id(id).titulo("Sistema web em Java")
            .descricao("Preciso de um sistema web em Java com Spring Boot, cadastro de clientes e relatorios. Ref " + id)
            .categoria("Web").urlProjeto("https://www.99freelas.com.br/project/sistema-web-" + id)
            .orcamento(BigDecimal.valueOf(1200)).dataCriacao(LocalDateTime.now()).build();
    }

    private void liberarReivindicacao() {
        Projeto gravado = projetoRepository.findById(id).orElseThrow();
        gravado.setDataProcessamento(LocalDateTime.now().minusHours(1));
        projetoRepository.save(gravado);
    }

    private long contar(TipoInteracao tipo) {
        return interacaoRepository.findByProjetoIdOrderByDataDesc(id).stream()
            .filter(interacao -> interacao.getTipo() == tipo).count();
    }

    private static String cadeia(Throwable erro) {
        StringBuilder texto = new StringBuilder();
        for (Throwable atual = erro; atual != null; atual = atual.getCause()) {
            texto.append(atual.getMessage()).append(" | ");
        }
        return texto.toString();
    }
}
