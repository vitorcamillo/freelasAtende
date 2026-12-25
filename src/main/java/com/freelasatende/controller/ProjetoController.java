package com.freelasatende.controller;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.StatusProjeto;
import com.freelasatende.repository.ProjetoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Controller para gerenciamento de projetos.
 */
@RestController
@RequestMapping("/api/projetos")
@RequiredArgsConstructor
public class ProjetoController {

    private static final String LIMITE_PADRAO = "200";
    private static final int LIMITE_MAXIMO = 500;

    private final ProjetoRepository projetoRepository;

    @GetMapping
    public ResponseEntity<List<Projeto>> listarProjetos(
            @RequestParam(required = false) StatusProjeto status,
            @RequestParam(defaultValue = LIMITE_PADRAO) int limite) {
        return ResponseEntity.ok(status != null
            ? projetoRepository.listarRecentesPorStatus(status, pagina(limite))
            : projetoRepository.listarRecentes(pagina(limite)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Projeto> buscarProjeto(@PathVariable Long id) {
        return projetoRepository.findById(id)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/nao-processados")
    public ResponseEntity<List<Projeto>> projetosNaoProcessados(
            @RequestParam(defaultValue = LIMITE_PADRAO) int limite) {
        return ResponseEntity.ok(projetoRepository.listarRecentesNaoProcessados(pagina(limite)));
    }

    private Pageable pagina(int limite) {
        return PageRequest.of(0, Math.max(1, Math.min(limite, LIMITE_MAXIMO)));
    }

    @PostMapping("/{id}/ignorar")
    public ResponseEntity<Void> ignorarProjeto(@PathVariable Long id) {
        return projetoRepository.findById(id)
            .map(projeto -> {
                projeto.setStatus(StatusProjeto.IGNORADO);
                projeto.setFoiProcessado(true);
                projeto.setDataProcessamento(java.time.LocalDateTime.now());
                projetoRepository.save(projeto);
                return ResponseEntity.ok().<Void>build();
            })
            .orElse(ResponseEntity.notFound().build());
    }
}
