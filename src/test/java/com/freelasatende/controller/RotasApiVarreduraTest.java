package com.freelasatende.controller;

import com.freelasatende.model.dto.ControleOverviewDTO;
import com.freelasatende.model.dto.DashboardStatsDTO;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.scheduler.PollingScheduler;
import com.freelasatende.service.impl.FreelancerLoginDriverless;
import com.freelasatende.service.impl.LoginAssistidoAutoTrigger;
import com.freelasatende.service.impl.LoginJavaDriverless;
import com.freelasatende.service.impl.MarketplaceGateway;
import com.freelasatende.service.impl.SystemHealthTracker;
import com.freelasatende.service.impl.TelegramServiceImpl;
import com.freelasatende.service.impl.UpworkLoginDriverless;
import com.freelasatende.service.interfaceServico.AprendizadoService;
import com.freelasatende.service.interfaceServico.AutenticacaoService;
import com.freelasatende.service.interfaceServico.AvaliadorIaService;
import com.freelasatende.service.interfaceServico.ControleOperacionalService;
import com.freelasatende.service.interfaceServico.DashboardService;
import com.freelasatende.service.interfaceServico.GerenciadorConexoesService;
import com.freelasatende.service.interfaceServico.HistoricoService;
import com.freelasatende.service.interfaceServico.MlLabService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Varredura de controle de acesso de TODAS as rotas /api/** e da pagina GET /dashboard
 * quando a requisicao vem de um cliente REMOTO (203.0.113.10), sem token
 * X-Control-Token/Authorization e sem cabecalhos X-Forwarded-For/X-Real-IP.
 *
 * Regra do sistema (app de um unico operador): toda rota /api/** exige origem local real
 * ou token (ControleApiAuthInterceptor, registrado em config/WebMvcConfig). So a casca
 * HTML de /dashboard abre sem token: ela nao carrega dados, e a navegacao do browser nao
 * teria como enviar o cabecalho; os dados vem das rotas /api/**, que exigem o token.
 *
 * Testes:
 * - nenhumaRotaAbertaAlemDaCascaDoPainel: quebra se surgir rota aberta fora de
 *   ROTAS_ABERTAS_PERMITIDAS (comando: mvn -Dtest='RotasApiVarreduraTest' test).
 * - todaRotaApiDevolve403ParaClienteRemoto: toda rota /api/** devolve exatamente 403.
 * - streamSseDeLogsAbreAssincronoERegistraUmEmitter e streamSseDeLogsRecusaClienteRemoto:
 *   cobrem a rota SSE a parte. A rota /api/dashboard/logs/stream fica FORA do laco HTTP:
 *   com o emitter SSE aberto o resultado assincrono nunca e setado e
 *   asyncDispatch/getAsyncResult travam a JVM (rodada 2 da fatia FA-REV-01). O MockMvc
 *   nao dispara o onCompletion do container; a remocao do emitter nao e provada aqui.
 *
 * Seguranca do proprio teste: TODOS os servicos/clients injetados nos 7 controllers sao
 * @MockBean — nenhuma chamada real (login em marketplace, gravacao de cookies, Telegram,
 * IA, navegador) acontece aqui; o teste verifica apenas a camada de acesso. Bancos usam
 * H2 em memoria (application-test.yml) e nao ha rede externa.
 */
@SpringBootTest(properties = {
    "scheduling.enabled=false",
    "ia.memoria-arquivo=target/test-memoria-varredura-rotas.json"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RotasApiVarreduraTest {

    /** IP de teste nao roteavel (TEST-NET-3) simulando cliente de fora da maquina. */
    private static final String IP_REMOTO = "203.0.113.10";

    /**
     * Rota SSE de logs: NAO entra no laco HTTP da varredura (emitter SSE aberto nunca
     * termina e asyncDispatch/getAsyncResult travam a JVM); tem testes dedicados.
     */
    private static final String ROTA_SSE_LOGS = "GET /api/dashboard/logs/stream";

    /** Unica rota que responde a cliente remoto sem token: HTML sem nenhum dado operacional. */
    private static final Set<String> ROTAS_ABERTAS_PERMITIDAS = Set.of("GET /dashboard");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    // Servicos/clients dos 7 controllers — todos mockados: nenhuma chamada real acontece.
    @MockBean
    private MarketplaceGateway marketplaceGateway;

    @MockBean
    private TelegramServiceImpl telegramService;

    @MockBean
    private GerenciadorConexoesService gerenciadorConexoesService;

    @MockBean
    private AutenticacaoService autenticacaoService;

    @MockBean
    private AvaliadorIaService avaliadorIaService;

    @MockBean
    private DashboardService dashboardService;

    @MockBean
    private HistoricoService historicoService;

    @MockBean
    private ControleOperacionalService controleOperacionalService;

    @MockBean
    private AprendizadoService aprendizadoService;

    @MockBean
    private MlLabService mlLabService;

    @MockBean
    private PollingScheduler pollingScheduler;

    @MockBean
    private SystemHealthTracker systemHealthTracker;

    @MockBean
    private LoginAssistidoAutoTrigger loginAssistidoAutoTrigger;

    @MockBean
    private LoginJavaDriverless loginJavaDriverless;

    @MockBean
    private UpworkLoginDriverless upworkLoginDriverless;

    @MockBean
    private FreelancerLoginDriverless freelancerLoginDriverless;

    @BeforeEach
    void prepararMockDosServicos() {
        reset(marketplaceGateway, telegramService, gerenciadorConexoesService, autenticacaoService,
            avaliadorIaService, dashboardService, historicoService, controleOperacionalService,
            aprendizadoService, mlLabService, pollingScheduler, systemHealthTracker,
            loginAssistidoAutoTrigger, loginJavaDriverless, upworkLoginDriverless,
            freelancerLoginDriverless);

        // Respostas "nice" apenas para a requisicao alcançar o handler sem NPE;
        // o que o teste avalia e somente o status do controle de acesso.
        when(marketplaceGateway.verificarLogins()).thenReturn(Map.of("99FREELAS", false));
        when(marketplaceGateway.verificarLoginPadrao()).thenReturn(false);
        when(marketplaceGateway.listarConversasInbox()).thenReturn(List.of());
        when(marketplaceGateway.listarMensagensConversa(anyLong(), anyBoolean())).thenReturn(List.of());
        when(gerenciadorConexoesService.getStatusConexoes()).thenReturn("mock-teste");
        when(gerenciadorConexoesService.temConexoesDisponiveis()).thenReturn(false);
        when(autenticacaoService.verificarSessaoValida()).thenReturn(false);
        when(avaliadorIaService.obterDiagnosticoMemoriaIa()).thenReturn(Map.of("saude", "OK"));
        when(dashboardService.getStats()).thenReturn(DashboardStatsDTO.builder().modoAtual("REGULAR").build());
        when(dashboardService.getProjetosRecentes(anyInt())).thenReturn(List.of());
        when(historicoService.buscarUltimas(anyInt())).thenReturn(List.of());
        when(controleOperacionalService.obterOverview()).thenReturn(ControleOverviewDTO.builder().build());
        when(aprendizadoService.buscarHistorico()).thenReturn(List.of());
        when(aprendizadoService.buscarRegrasAprendidas()).thenReturn(List.of());
        when(pollingScheduler.getModoAtual()).thenReturn(ModoSistema.REGULAR);
    }

    @AfterEach
    void garantirMapaEmittersVazio() throws Exception {
        // Encerramento de seguranca (mesmo padrao dos testes do DashboardController):
        // nenhum teste desta classe pode deixar emitter residual recebendo broadcasts.
        Field campo = DashboardController.class.getDeclaredField("EMITTERS");
        campo.setAccessible(true);
        ((Collection<?>) campo.get(null)).clear();
    }

    @Test
    @DisplayName("Nenhuma rota /api/** abre para cliente remoto; so a casca HTML de /dashboard")
    void nenhumaRotaAbertaAlemDaCascaDoPainel() {
        List<RotaVarredura> rotas = rotasAlvoDaVarredura();
        assertTrue(rotas.size() >= 60,
            () -> "A varredura deveria encontrar todas as rotas /api/** e /dashboard, encontrou: " + rotas);

        Set<String> abertas = new LinkedHashSet<>();
        rotasAbertas(rotas).forEach((rota, status) -> abertas.add(rota.toString()));

        assertEquals(ROTAS_ABERTAS_PERMITIDAS, abertas, () ->
            "Rotas acessiveis por cliente remoto (203.0.113.10, sem token, sem X-Forwarded-For): "
            + "proteja no ControleApiAuthInterceptor ou justifique em ROTAS_ABERTAS_PERMITIDAS");
    }

    @Test
    @DisplayName("Toda rota /api/** devolve 403 para cliente remoto sem token")
    void todaRotaApiDevolve403ParaClienteRemoto() {
        List<String> violacoes = rotasAlvoDaVarredura().stream()
            .filter(rota -> rota.padrao().startsWith("/api/"))
            .filter(rota -> !rota.toString().equals(ROTA_SSE_LOGS)) // SSE: testes dedicados
            .map(rota -> Map.entry(rota, statusComoClienteRemoto(rota)))
            .filter(entrada -> entrada.getValue() != 403)
            .map(entrada -> entrada.getKey() + " -> " + entrada.getValue() + " (esperado 403)")
            .toList();

        assertTrue(violacoes.isEmpty(), () ->
            "Rotas que ainda aceitam cliente remoto (203.0.113.10, sem token, sem X-Forwarded-For):\n  "
            + String.join("\n  ", violacoes));
    }

    @Test
    @DisplayName("Stream SSE de logs recusa cliente remoto sem abrir requisicao assincrona")
    void streamSseDeLogsRecusaClienteRemoto() throws Exception {
        int emittersAntes = emittersRegistrados().size();

        MvcResult resultado = mockMvc.perform(MockMvcRequestBuilders
                .get("/api/dashboard/logs/stream")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .with(request -> {
                    request.setRemoteAddr(IP_REMOTO);
                    return request;
                }))
            .andReturn();

        assertEquals(403, resultado.getResponse().getStatus());
        assertEquals(false, resultado.getRequest().isAsyncStarted());
        assertEquals(emittersAntes, emittersRegistrados().size());
    }

    @Test
    @Timeout(30)
    @DisplayName("Stream SSE de logs abre assincrono e registra exatamente um emitter")
    void streamSseDeLogsAbreAssincronoERegistraUmEmitter() throws Exception {
        List<SseEmitter> emittersAntes = emittersRegistrados();

        try {
            MvcResult resultado = mockMvc.perform(MockMvcRequestBuilders
                    .get("/api/dashboard/logs/stream")
                    .accept(MediaType.TEXT_EVENT_STREAM))
                .andReturn();

            assertTrue(resultado.getRequest().isAsyncStarted(),
                "GET /api/dashboard/logs/stream deve abrir requisicao assincrona (SSE)");
            assertEquals(emittersAntes.size() + 1, emittersRegistrados().size(),
                "A requisicao SSE deve registrar exatamente 1 novo emitter no mapa estatico do controller");
        } finally {
            // So limpeza: o MockMvc nao dispara o onCompletion do container, entao este teste
            // NAO prova a remocao pelo controller (asserir depois da limpeza seria tautologia).
            encerrarEmittersNovos(emittersAntes);
        }
    }

    private List<RotaVarredura> rotasAlvoDaVarredura() {
        List<RotaVarredura> rotas = new ArrayList<>();

        handlerMapping.getHandlerMethods().forEach((mapeamento, handler) -> {
            Set<String> padroes = padroesDoMapeamento(mapeamento);
            Set<RequestMethod> metodosHttp = mapeamento.getMethodsCondition().getMethods();
            Set<RequestMethod> metodosEfetivos =
                metodosHttp.isEmpty() ? EnumSet.of(RequestMethod.GET) : metodosHttp;

            for (String padrao : padroes) {
                boolean alvo = padrao.startsWith("/api/") || padrao.equals("/dashboard");
                if (!alvo) {
                    continue;
                }
                for (RequestMethod metodo : metodosEfetivos) {
                    rotas.add(new RotaVarredura(metodo, padrao));
                }
            }
        });

        rotas.sort(Comparator.comparing(RotaVarredura::toString));
        return rotas;
    }

    private Set<String> padroesDoMapeamento(RequestMappingInfo mapeamento) {
        Set<String> padroes = new LinkedHashSet<>();
        if (mapeamento.getPathPatternsCondition() != null) {
            padroes.addAll(mapeamento.getPathPatternsCondition().getPatternValues());
        }
        if (mapeamento.getPatternsCondition() != null) {
            padroes.addAll(mapeamento.getPatternsCondition().getPatterns());
        }
        return padroes;
    }

    /**
     * Executa a requisicao como cliente remoto (IP 203.0.113.10), sem token e sem
     * X-Forwarded-For/X-Real-IP, preenchendo variaveis de path com "1" e corpo JSON
     * minimo em POST/PUT/PATCH. Excecao que escapa da camada web equivale a 500
     * (o controle de acesso nao barrou) — devolvida como status 500 aberto.
     *
     * Emitter criado por requisicao assincrona eventual e encerrado no finally
     * (complete() dispara na hora o onCompletion que o remove do mapa estatico
     * EMITTERS); a rota SSE de logs NAO passa por aqui (teste dedicado proprio).
     */
    private int statusComoClienteRemoto(RotaVarredura rota) {
        String caminho = rota.padrao().replaceAll("\\{[^}]+}", "1");

        MockHttpServletRequestBuilder requisicao =
            MockMvcRequestBuilders.request(HttpMethod.valueOf(rota.metodo().name()), caminho)
                .with(request -> {
                    request.setRemoteAddr(IP_REMOTO);
                    return request;
                });

        if (rota.metodo() == RequestMethod.POST
            || rota.metodo() == RequestMethod.PUT
            || rota.metodo() == RequestMethod.PATCH) {
            requisicao.contentType(MediaType.APPLICATION_JSON).content("{}");
        }

        List<SseEmitter> emittersAntes = emittersRegistrados();
        try {
            return mockMvc.perform(requisicao).andReturn().getResponse().getStatus();
        } catch (Exception falhaNaCamadaWeb) {
            return 500;
        } finally {
            encerrarEmittersNovos(emittersAntes);
        }
    }

    /**
     * Completa qualquer emitter criado pela requisicao que tenha ficado no mapa
     * EMITTERS — o complete() dispara na hora o onCompletion do controller, que o
     * remove. Propositalmente NAO usa asyncDispatch/getAsyncResult: com o emitter
     * SSE aberto o resultado assincrono nunca e setado e a espera pelo fim do
     * dispatch travou a JVM (rodada 2 da fatia FA-REV-01).
     */
    private void encerrarEmittersNovos(List<SseEmitter> emittersAntes) {
        for (SseEmitter emitter : emittersRegistrados()) {
            if (!emittersAntes.contains(emitter)) {
                try {
                    emitter.complete();
                } catch (Exception emitterJaFechado) {
                    // onCompletion do controller ja removeu o emitter do mapa
                }
            }
        }
        // MockMvc nao dispara o onCompletion do container: remove do mapa REAL o que este teste criou.
        try {
            Field campo = DashboardController.class.getDeclaredField("EMITTERS");
            campo.setAccessible(true);
            ((Collection<?>) campo.get(null)).removeIf(e -> !emittersAntes.contains(e));
        } catch (ReflectiveOperationException erro) {
            throw new IllegalStateException("Nao foi possivel limpar EMITTERS do DashboardController", erro);
        }
    }

    /**
     * Copia do mapa estatico EMITTERS do DashboardController (sem API publica).
     * Usado para garantir que a varredura nao deixe emitter vazando entre testes.
     */
    @SuppressWarnings("unchecked")
    private List<SseEmitter> emittersRegistrados() {
        try {
            Field campo = DashboardController.class.getDeclaredField("EMITTERS");
            campo.setAccessible(true);
            return new ArrayList<>((Collection<SseEmitter>) campo.get(null));
        } catch (ReflectiveOperationException erro) {
            throw new IllegalStateException("Nao foi possivel ler EMITTERS do DashboardController", erro);
        }
    }

    private Map<RotaVarredura, Integer> rotasAbertas(List<RotaVarredura> rotas) {
        Map<RotaVarredura, Integer> abertas = new LinkedHashMap<>();
        for (RotaVarredura rota : rotas) {
            if (rota.toString().equals(ROTA_SSE_LOGS)) {
                // Fora do laco: emitter SSE aberto nunca termina e asyncDispatch/getAsyncResult
                // travam a JVM; a recusa a cliente remoto tem teste dedicado
                // (streamSseDeLogsRecusaClienteRemoto).
                continue;
            }
            int status = statusComoClienteRemoto(rota);
            if (status != 401 && status != 403) {
                abertas.put(rota, status);
            }
        }
        return abertas;
    }

    private record RotaVarredura(RequestMethod metodo, String padrao) {
        @Override
        public String toString() {
            return metodo + " " + padrao;
        }
    }
}
