package com.freelasatende.repository;

import com.freelasatende.model.entity.Aprendizado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository para operações com aprendizados.
 */
@Repository
public interface AprendizadoRepository extends JpaRepository<Aprendizado, Long> {

    List<Aprendizado> findByProjetoIdOrderByDataDesc(Long projetoId);

    List<Aprendizado> findByFoiAprovadoTrueOrderByDataDesc();

    List<Aprendizado> findTop20ByStatusRegraOrderByDataDesc(com.freelasatende.model.enums.StatusRegraAprendida statusRegra);

    long countByStatusRegra(com.freelasatende.model.enums.StatusRegraAprendida statusRegra);

    boolean existsByChaveOrigem(String chaveOrigem);

    @org.springframework.data.jpa.repository.Query("select a.chaveOrigem from Aprendizado a where a.chaveOrigem in ?1")
    java.util.Set<String> buscarChavesExistentes(java.util.Collection<String> chaves);

    List<Aprendizado> findTop150ByOrigemFeedbackAndFoiAprovadoTrueOrderByDataDesc(String origem);

    /** Orientacoes digitadas pelo dono; os textos fixos dos botoes ficam fora para nao esgotar o limite. */
    @org.springframework.data.jpa.repository.Query("""
        select a.feedbackUsuario from Aprendizado a
        where a.foiAprovado = true and a.origemFeedback in ('REESCRITA', 'RESPOSTA_DUVIDA_DONO')
          and a.feedbackUsuario not like '%Reescreva a mensagem atual criando uma alternativa diferente%'
          and a.feedbackUsuario not like '%Reescreva a mensagem atual com tom mais humano, direto e natural%'
          and a.feedbackUsuario not like '%Reescreva a mensagem atual em no maximo 350 caracteres%'
          and a.feedbackUsuario not like '%Reescreva dizendo cada coisa uma unica vez%'
        group by a.feedbackUsuario
        order by max(a.data) desc, max(a.id) desc
        """)
    List<String> buscarOrientacoesDigitadas(org.springframework.data.domain.Pageable limite);
}
