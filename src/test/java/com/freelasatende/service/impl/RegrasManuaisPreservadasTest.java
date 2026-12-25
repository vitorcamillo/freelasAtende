package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.IaConfig;
import com.freelasatende.model.entity.Aprendizado;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.repository.AprendizadoRepository;
import com.freelasatende.service.interfaceServico.IaProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RegrasManuaisPreservadasTest {
    @TempDir Path pasta;
    private final ObjectMapper mapper = new ObjectMapper();
    private final IaProvider ia = mock(IaProvider.class);
    private final Object lock = new Object();

    private boolean avaliar(Path arquivo, long id) {
        Projeto projeto = mock(Projeto.class);
        when(projeto.getId()).thenReturn(id);
        return AvaliadorIaMemoriaHelper.atualizarMemoria(projeto, true, "ok", arquivo.toString(), lock, mapper, ia);
    }

    @Test
    void editarOuExcluirRegraLegadaRemoveTextoAntigoDoPrompt() throws Exception {
        Path arquivo = pasta.resolve("legado.json");
        Files.writeString(arquivo, """
            {"ultima_edicao_manual":"ontem","regras_consolidadas":"Antiga"}
            """);
        for (String nova : java.util.List.of("Nova", "")) {
            AvaliadorIaMemoriaHelper.salvarRegrasConsolidadas(nova, arquivo.toString(), lock, mapper);
            String prompt = AvaliadorIaMemoriaPromptHelper.formatarContexto(mapper.readTree(arquivo.toFile()),
                AvaliadorIaMemoriaHelper.ContextoUso.TRIAGEM);
            assertFalse(prompt.contains("Antiga"));
            assertEquals(!nova.isEmpty(), prompt.contains("Nova"));
        }
    }

    @Test
    void aprendizadoPreservaEdicaoLegada() throws Exception {
        Path arquivo = pasta.resolve("memoria.json");
        Files.writeString(arquivo, """
            {"ultima_edicao_manual":"ontem","regras_consolidadas":"Confirmar preço"}
            """);
        var repo = mock(AprendizadoRepository.class);
        var service = new AprendizadoServiceImpl(repo, mapper);
        ReflectionTestUtils.setField(service, "arquivoMemoria", arquivo.toString());
        var item = Aprendizado.builder().regrasAprendidas("Revisar prazo").build();
        when(repo.save(item)).thenReturn(item);
        service.salvar(item);
        var root = mapper.readTree(Files.readString(arquivo));
        assertEquals("Confirmar preço", root.path("regras_manuais").asText());
        String prompt = AvaliadorIaMemoriaPromptHelper.formatarContexto(root, AvaliadorIaMemoriaHelper.ContextoUso.TRIAGEM);
        assertTrue(prompt.contains("Confirmar preço"));
        assertTrue(prompt.contains("Revisar prazo"));
    }

    @Test
    void otimizacaoPreservaAlteracoesConcorrentes() throws Exception {
        Path arquivo = pasta.resolve("memoria.json");
        var root = mapper.createObjectNode();
        var itens = root.putArray("historico_recente");
        for (int i = 1; i <= 31; i++) itens.addObject().put("id", i);
        Files.writeString(arquivo, root.toString());
        assertTrue(avaliar(arquivo, 32));
        assertFalse(avaliar(arquivo, 33));
        var config = mock(IaConfig.class);
        when(config.getMaxRetries()).thenReturn(1);
        when(ia.enviar(anyString(), anyInt())).thenAnswer(inv -> {
            CompletableFuture.runAsync(() -> {
                AvaliadorIaMemoriaHelper.salvarRegrasConsolidadas("Manual", arquivo.toString(), lock, mapper);
                avaliar(arquivo, 34);
            }).get(3, TimeUnit.SECONDS);
            return "Manual\nResumo";
        });
        AvaliadorIaMemoriaHelper.otimizarMemoriaContexto(config, ia, arquivo.toString(), lock, mapper);
        var atual = mapper.readTree(Files.readString(arquivo));
        assertEquals("Manual", atual.path("regras_manuais").asText());
        assertEquals(11, atual.path("historico_recente").size());
        assertEquals(34, atual.at("/historico_recente/10/id").asInt());
        String prompt = AvaliadorIaMemoriaPromptHelper.formatarContexto(atual, AvaliadorIaMemoriaHelper.ContextoUso.TRIAGEM);
        assertTrue(prompt.contains("Resumo"));
        assertEquals(1, prompt.lines().filter("Manual"::equals).count());
    }

    @Test
    void copiaAntesDeRecriar() throws Exception {
        Path arquivo = pasta.resolve("memoria.json");
        Files.writeString(arquivo, "{quebrado");
        avaliar(arquivo, 1);
        try (var backups = Files.newDirectoryStream(pasta, "memoria.json.corrompido-*")) {
            assertEquals("{quebrado", Files.readString(backups.iterator().next()));
        }
        assertEquals(1, mapper.readTree(Files.readString(arquivo)).path("historico_recente").size());
    }

    @Test
    void conversaUsaMotivoMaisRecente() {
        var root = mapper.createObjectNode();
        var regras = root.putArray("regras_ensinamento");
        for (String motivo : new String[]{"antigo", "novo"}) {
            regras.addObject().put("tipo_acao", "RESPONDER_CONVERSA").put("regra", "Consultar").put("motivo", motivo);
        }
        String prompt = AvaliadorIaMemoriaPromptHelper.formatarContexto(root, AvaliadorIaMemoriaHelper.ContextoUso.CONVERSA);
        assertTrue(prompt.contains("[novo] Consultar"));
        assertFalse(prompt.contains("antigo"));
    }
}
