package com.freelasatende.controller;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.StatusProjeto;
import com.freelasatende.repository.ProjetoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A listagem da API nunca devolve a tabela inteira e traz os projetos mais recentes primeiro. */
@DataJpaTest
@ActiveProfiles("test")
class ProjetoControllerListagemTest {

    @Autowired
    private ProjetoRepository repository;

    private ProjetoController controller;

    @BeforeEach
    void preparar() {
        controller = new ProjetoController(repository);
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        salvar(1L, StatusProjeto.NOVO, false, base);
        salvar(2L, StatusProjeto.IGNORADO, true, base.plusHours(2));
        salvar(3L, StatusProjeto.NOVO, false, base.plusHours(1));
        salvar(4L, StatusProjeto.NOVO, false, null);
    }

    @Test
    @DisplayName("mais recente primeiro, com a linha sem data no fim")
    void ordenaDoMaisRecenteComLinhaSemDataNoFim() {
        assertEquals(List.of(2L, 3L, 1L, 4L), ids(controller.listarProjetos(null, 200).getBody()));
        assertEquals(List.of(3L, 1L, 4L), ids(controller.listarProjetos(StatusProjeto.NOVO, 200).getBody()));
        assertEquals(List.of(3L, 1L, 4L), ids(controller.projetosNaoProcessados(200).getBody()));
    }

    @Test
    @DisplayName("respeita o limite pedido e corrige limite fora da faixa")
    void respeitaOLimite() {
        assertEquals(List.of(2L, 3L), ids(controller.listarProjetos(null, 2).getBody()));
        assertEquals(List.of(2L), ids(controller.listarProjetos(null, 0).getBody()));
        assertEquals(4, controller.listarProjetos(null, 1_000_000).getBody().size());
    }

    private void salvar(Long id, StatusProjeto status, boolean processado, LocalDateTime criacao) {
        repository.save(Projeto.builder()
            .id(id).titulo("Projeto " + id).status(status).foiProcessado(processado).dataCriacao(criacao).build());
    }

    private List<Long> ids(List<Projeto> projetos) {
        return projetos.stream().map(Projeto::getId).toList();
    }
}
