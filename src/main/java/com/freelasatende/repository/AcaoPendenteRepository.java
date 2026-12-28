package com.freelasatende.repository;

import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Interacao;
import com.freelasatende.model.enums.TipoInteracao;
import org.springframework.data.domain.Pageable;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface AcaoPendenteRepository extends JpaRepository<AcaoPendente, Long> {

    @Query("""
        select p from Interacao p
        where p.tipo = :proposta and p.data >= :inicio and p.data < :limite
          and p.projetoId is not null and p.plataforma = :plataforma
          and not exists (
              select m.id from Interacao m
              where m.plataforma = p.plataforma and m.projetoId = p.projetoId
                and m.tipo = :resposta and m.data > p.data)
          and not exists (
              select a.id from AcaoPendente a
              where a.plataforma = p.plataforma and a.projetoId = p.projetoId
                and (a.tipo = :cancelamento or a.status = :pendente))
        order by p.data, p.id
        """)
    List<Interacao> buscarPropostasParaCancelamento(
        @Param("plataforma") PlataformaFreela plataforma,
        @Param("inicio") LocalDateTime inicio, @Param("limite") LocalDateTime limite,
        @Param("proposta") TipoInteracao proposta, @Param("resposta") TipoInteracao resposta,
        @Param("cancelamento") TipoAcaoPendente cancelamento, @Param("pendente") StatusAcaoPendente pendente,
        Pageable pagina);

    List<AcaoPendente> findByStatusOrderByDataCriacaoDesc(StatusAcaoPendente status);

    /**
     * Transicao de status atomica: so altera a acao se ela ainda estiver no
     * status esperado. Retorna a quantidade de linhas alteradas (0 significa que
     * outra thread/processo ja processou a acao).
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update AcaoPendente a set a.status = :novoStatus, a.dataAtualizacao = :agora "
        + "where a.id = :acaoId and a.status = :statusAtual")
    int transicaoAtomicaDeStatus(
        @Param("acaoId") Long acaoId,
        @Param("statusAtual") StatusAcaoPendente statusAtual,
        @Param("novoStatus") StatusAcaoPendente novoStatus,
        @Param("agora") LocalDateTime agora
    );

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update AcaoPendente a set a.status = com.freelasatende.model.enums.StatusAcaoPendente.PENDENTE, "
        + "a.observacaoUsuario = :observacao, a.dataAtualizacao = :agora "
        + "where a.id = :id and a.status = com.freelasatende.model.enums.StatusAcaoPendente.APROVADA "
        + "and a.dataAtualizacao = :reivindicadaEm")
    int devolverAprovada(@Param("id") Long id, @Param("reivindicadaEm") LocalDateTime reivindicadaEm,
        @Param("observacao") String observacao, @Param("agora") LocalDateTime agora);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update AcaoPendente a set a.payloadJson = :novo, a.dataAtualizacao = :agora "
        + "where a.id = :id and a.payloadJson = :lido "
        + "and a.status = com.freelasatende.model.enums.StatusAcaoPendente.PENDENTE")
    int registrarTelegram(@Param("id") Long id, @Param("lido") String lido,
        @Param("novo") String novo, @Param("agora") LocalDateTime agora);

    /**
     * Troca o rascunho so enquanto a acao estiver PENDENTE. Um {@code save()} da entidade
     * inteira, carregada antes de uma chamada longa a IA, regravaria PENDENTE por cima de uma
     * acao ja aprovada e enviada. Retorna 0 quando ela foi tratada no meio do caminho.
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update AcaoPendente a set a.payloadJson = :payloadJson, a.observacaoUsuario = :observacao, "
        + "a.dataAtualizacao = :agora where a.id = :acaoId "
        + "and (a.payloadJson = :lido or (a.payloadJson is null and :lido is null)) "
        + "and a.status = com.freelasatende.model.enums.StatusAcaoPendente.PENDENTE")
    int atualizarRascunhoPendente(
        @Param("lido") String lido,
        @Param("acaoId") Long acaoId,
        @Param("payloadJson") String payloadJson,
        @Param("observacao") String observacao,
        @Param("agora") LocalDateTime agora
    );

    /** Encerra a acao com uma observacao, tambem so enquanto ela estiver PENDENTE. */
    @Transactional
    @Modifying
    @Query("update AcaoPendente a set a.status = :novoStatus, a.observacaoUsuario = :observacao, "
        + "a.dataAtualizacao = :agora where a.id = :acaoId "
        + "and a.status = com.freelasatende.model.enums.StatusAcaoPendente.PENDENTE")
    int encerrarPendente(
        @Param("acaoId") Long acaoId,
        @Param("novoStatus") StatusAcaoPendente novoStatus,
        @Param("observacao") String observacao,
        @Param("agora") LocalDateTime agora
    );

    /** Encerra um card ainda PENDENTE so se ninguem mexeu nele desde que o payload foi lido. */
    @Transactional
    @Modifying
    @Query("update AcaoPendente a set a.status = :novoStatus, a.observacaoUsuario = :observacao, "
        + "a.dataAtualizacao = :agora where a.id = :acaoId and a.payloadJson = :payloadLido "
        + "and a.status = com.freelasatende.model.enums.StatusAcaoPendente.PENDENTE")
    int encerrarPendenteIntocada(
        @Param("acaoId") Long acaoId,
        @Param("payloadLido") String payloadLido,
        @Param("novoStatus") StatusAcaoPendente novoStatus,
        @Param("observacao") String observacao,
        @Param("agora") LocalDateTime agora
    );

    /** Status gravado agora, sem passar pela entidade em memoria. */
    @Query("select a.status from AcaoPendente a where a.id = :acaoId")
    StatusAcaoPendente buscarStatus(@Param("acaoId") Long acaoId);

    /** Payload gravado agora: a consulta por coluna nao devolve a entidade velha da sessao. */
    @Query("select a.payloadJson from AcaoPendente a where a.id = :acaoId")
    String buscarPayload(@Param("acaoId") Long acaoId);

    /**
     * Descarta a acao de uma execucao que perdeu a posse do projeto: UPDATE direto (fora do
     * fencing de gravacao), so enquanto ela ainda estiver PENDENTE ou APROVADA.
     */
    @Transactional
    @Modifying
    @Query("update AcaoPendente a set a.status = com.freelasatende.model.enums.StatusAcaoPendente.REJEITADA, "
        + "a.observacaoUsuario = :observacao, a.dataAtualizacao = :agora where a.id = :acaoId "
        + "and a.status in (com.freelasatende.model.enums.StatusAcaoPendente.PENDENTE, "
        + "com.freelasatende.model.enums.StatusAcaoPendente.APROVADA)")
    int descartarAcaoDeExecucaoSemPosse(
        @Param("acaoId") Long acaoId,
        @Param("observacao") String observacao,
        @Param("agora") LocalDateTime agora
    );

    long countByPlataformaAndTipoAndStatus(PlataformaFreela plataforma, TipoAcaoPendente tipo, StatusAcaoPendente status);

    long countByStatus(StatusAcaoPendente status);

    long countByProjetoIdAndStatus(Long projetoId, StatusAcaoPendente status);

    long countByPlataformaAndProjetoIdAndStatus(
        PlataformaFreela plataforma,
        Long projetoId,
        StatusAcaoPendente status
    );

    long countByPlataformaAndProjetoIdAndTipoAndStatusIn(
        PlataformaFreela plataforma,
        Long projetoId,
        TipoAcaoPendente tipo,
        Collection<StatusAcaoPendente> statuses
    );

    long countByConversaIdAndStatus(Long conversaId, StatusAcaoPendente status);

    String OUTRAS_ABERTAS = "select count(a) from AcaoPendente a where a.plataforma = :plataforma and a.id <> :id "
        + "and (a.status = com.freelasatende.model.enums.StatusAcaoPendente.PENDENTE "
        + "or (a.status = com.freelasatende.model.enums.StatusAcaoPendente.APROVADA "
        + "and a.dataAtualizacao >= :aprovadaDesde)) and ";

    /**
     * Outras acoes abertas do mesmo projeto, sem contar a propria: PENDENTE ou APROVADA
     * recente (em processamento; a aprovacao reivindica a acao antes da politica).
     */
    @Query(OUTRAS_ABERTAS + "a.projetoId = :projetoId")
    long contarOutrasAbertasDoProjeto(
        @Param("plataforma") PlataformaFreela plataforma,
        @Param("projetoId") Long projetoId,
        @Param("id") Long id,
        @Param("aprovadaDesde") LocalDateTime aprovadaDesde
    );

    /** Mesmo criterio de {@link #contarOutrasAbertasDoProjeto} por conversa. */
    @Query(OUTRAS_ABERTAS + "a.conversaId = :conversaId")
    long contarOutrasAbertasDaConversa(
        @Param("plataforma") PlataformaFreela plataforma,
        @Param("conversaId") Long conversaId,
        @Param("id") Long id,
        @Param("aprovadaDesde") LocalDateTime aprovadaDesde
    );

    boolean existsByPlataformaAndConversaIdAndStatusAndDataAtualizacaoGreaterThanEqual(
        PlataformaFreela plataforma, Long conversaId, StatusAcaoPendente status, LocalDateTime desde);

    long countByPlataformaAndConversaIdAndStatus(
        PlataformaFreela plataforma,
        Long conversaId,
        StatusAcaoPendente status
    );

    Optional<AcaoPendente> findFirstByProjetoIdAndStatusOrderByDataCriacaoDesc(Long projetoId, StatusAcaoPendente status);

    Optional<AcaoPendente> findFirstByPlataformaAndProjetoIdAndStatusOrderByDataCriacaoDesc(
        PlataformaFreela plataforma,
        Long projetoId,
        StatusAcaoPendente status
    );

    Optional<AcaoPendente> findFirstByPlataformaAndProjetoIdAndTipoAndStatusOrderByDataCriacaoDesc(
        PlataformaFreela plataforma,
        Long projetoId,
        TipoAcaoPendente tipo,
        StatusAcaoPendente status
    );

    Optional<AcaoPendente> findFirstByPlataformaAndTipoAndStatusOrderByDataAtualizacaoDesc(
        PlataformaFreela plataforma,
        TipoAcaoPendente tipo,
        StatusAcaoPendente status
    );

    Optional<AcaoPendente> findFirstByPlataformaAndProjetoIdAndTipoInOrderByIdDesc(
        PlataformaFreela plataforma,
        Long projetoId,
        Collection<TipoAcaoPendente> tipos
    );

    boolean existsByPlataformaAndProjetoIdAndTipoInAndObservacaoUsuarioInAndDataCriacaoBefore(
        PlataformaFreela plataforma,
        Long projetoId,
        Collection<TipoAcaoPendente> tipos,
        Collection<String> observacoes,
        LocalDateTime limite
    );

    List<AcaoPendente> findByPlataformaAndProjetoIdAndTipoAndStatusOrderByDataCriacaoDesc(
        PlataformaFreela plataforma,
        Long projetoId,
        TipoAcaoPendente tipo,
        StatusAcaoPendente status
    );

    Optional<AcaoPendente> findFirstByConversaIdAndTipoAndStatusOrderByDataCriacaoDesc(
        Long conversaId, TipoAcaoPendente tipo, StatusAcaoPendente status
    );

    Optional<AcaoPendente> findFirstByPlataformaAndConversaIdAndTipoAndStatusOrderByDataCriacaoDesc(
        PlataformaFreela plataforma,
        Long conversaId,
        TipoAcaoPendente tipo,
        StatusAcaoPendente status
    );

    @Query("select a from AcaoPendente a where a.plataforma = :plataforma and a.lanceRevisadoEm is null "
        + "and a.tipo = com.freelasatende.model.enums.TipoAcaoPendente.ENVIAR_PROPOSTA "
        + "and a.status = com.freelasatende.model.enums.StatusAcaoPendente.EXECUTADA "
        + "and a.dataAtualizacao between :de and :ate "
        + "and a.payloadJson like '%\"prazoDias\":%' and a.payloadJson not like '%\"prazoDias\":null%' "
        + "order by a.dataAtualizacao, a.id")
    List<AcaoPendente> buscarLancesParaRevisar(
        @Param("plataforma") PlataformaFreela plataforma,
        @Param("de") LocalDateTime de,
        @Param("ate") LocalDateTime ate,
        org.springframework.data.domain.Pageable limite
    );

    @Query("select a from AcaoPendente a where a.plataforma = :plataforma "
        + "and a.tipo = com.freelasatende.model.enums.TipoAcaoPendente.ENVIAR_PROPOSTA "
        + "and a.status = com.freelasatende.model.enums.StatusAcaoPendente.EXECUTADA "
        + "and a.dataAtualizacao >= :de "
        + "and a.payloadJson like '%\"prazoDias\":%' and a.payloadJson not like '%\"prazoDias\":null%' "
        + "and not exists (select r.projetoId from ResultadoLance r where r.projetoId = a.projetoId "
        + "and (r.situacao <> com.freelasatende.model.enums.SituacaoLance.ABERTO "
        + "or r.conferidoEm > :conferidoAntesDe)) "
        + "order by a.dataAtualizacao, a.id")
    List<AcaoPendente> buscarLancesSemResultado(
        @Param("plataforma") PlataformaFreela plataforma,
        @Param("de") LocalDateTime de,
        @Param("conferidoAntesDe") LocalDateTime conferidoAntesDe,
        org.springframework.data.domain.Pageable limite
    );

    /** 1 = esta execucao ficou com a revisao; 0 = o lance ja foi revisado. */
    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update AcaoPendente a set a.lanceRevisadoEm = :agora where a.id = :id and a.lanceRevisadoEm is null")
    int reivindicarRevisaoDoLance(@Param("id") Long id, @Param("agora") LocalDateTime agora);

    /** Nada saiu: a revisao volta a ficar disponivel. */
    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update AcaoPendente a set a.lanceRevisadoEm = null where a.id = :id")
    void liberarRevisaoDoLance(@Param("id") Long id);

    boolean existsByPlataformaAndTipoAndStatusAndDataAtualizacaoAfterAndObservacaoUsuarioContainingIgnoreCase(
        PlataformaFreela plataforma, TipoAcaoPendente tipo, StatusAcaoPendente status, LocalDateTime depoisDe, String texto);
}
