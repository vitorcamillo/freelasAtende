package com.freelasatende.repository;

import com.freelasatende.model.entity.MensagemClienteRegistro;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusMensagemCliente;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface MensagemClienteRegistroRepository extends JpaRepository<MensagemClienteRegistro, Long> {

    List<MensagemClienteRegistro> findTop50ByOrderByDataDesc();

    List<MensagemClienteRegistro> findTop20ByStatusOrderByDataDesc(StatusMensagemCliente status);

    long countByStatus(StatusMensagemCliente status);

    boolean existsByFingerprintAndStatusIn(String fingerprint, Collection<StatusMensagemCliente> statuses);

    boolean existsByPlataformaAndFingerprintAndStatusIn(
        PlataformaFreela plataforma,
        String fingerprint,
        Collection<StatusMensagemCliente> statuses
    );

    boolean existsByFingerprintAndProjetoIdAndStatusIn(
        String fingerprint,
        Long projetoId,
        Collection<StatusMensagemCliente> statuses
    );

    boolean existsByPlataformaAndFingerprintAndProjetoIdAndStatusIn(
        PlataformaFreela plataforma,
        String fingerprint,
        Long projetoId,
        Collection<StatusMensagemCliente> statuses
    );

    boolean existsByFingerprintAndConversaIdAndStatusIn(
        String fingerprint,
        Long conversaId,
        Collection<StatusMensagemCliente> statuses
    );

    boolean existsByPlataformaAndFingerprintAndConversaIdAndStatusIn(
        PlataformaFreela plataforma,
        String fingerprint,
        Long conversaId,
        Collection<StatusMensagemCliente> statuses
    );

    boolean existsByProjetoIdAndStatusIn(Long projetoId, Collection<StatusMensagemCliente> statuses);

    boolean existsByPlataformaAndProjetoIdAndStatusIn(
        PlataformaFreela plataforma,
        Long projetoId,
        Collection<StatusMensagemCliente> statuses
    );

    boolean existsByConversaIdAndStatusIn(Long conversaId, Collection<StatusMensagemCliente> statuses);

    boolean existsByPlataformaAndConversaIdAndStatusIn(
        PlataformaFreela plataforma,
        Long conversaId,
        Collection<StatusMensagemCliente> statuses
    );

    Optional<MensagemClienteRegistro> findFirstByProjetoIdAndStatusInOrderByDataDesc(
        Long projetoId,
        Collection<StatusMensagemCliente> statuses
    );

    Optional<MensagemClienteRegistro> findFirstByPlataformaAndProjetoIdAndStatusInOrderByDataDesc(
        PlataformaFreela plataforma,
        Long projetoId,
        Collection<StatusMensagemCliente> statuses
    );

    Optional<MensagemClienteRegistro> findFirstByConversaIdAndStatusInOrderByDataDesc(
        Long conversaId,
        Collection<StatusMensagemCliente> statuses
    );

    Optional<MensagemClienteRegistro> findFirstByPlataformaAndConversaIdAndStatusInOrderByDataDesc(
        PlataformaFreela plataforma,
        Long conversaId,
        Collection<StatusMensagemCliente> statuses
    );

    List<MensagemClienteRegistro> findByProjetoIdAndStatus(Long projetoId, StatusMensagemCliente status);

    List<MensagemClienteRegistro> findByPlataformaAndProjetoIdAndStatus(
        PlataformaFreela plataforma,
        Long projetoId,
        StatusMensagemCliente status
    );

    List<MensagemClienteRegistro> findByConversaIdAndStatus(Long conversaId, StatusMensagemCliente status);

    List<MensagemClienteRegistro> findByPlataformaAndConversaIdAndStatus(
        PlataformaFreela plataforma,
        Long conversaId,
        StatusMensagemCliente status
    );

    @org.springframework.data.jpa.repository.Query("""
        select m.textoPreview from MensagemClienteRegistro m
        where m.plataforma = ?1 and (m.conversaId = ?2 or m.projetoId = ?3) and m.status in ?4
        """)
    List<String> buscarPreviews(PlataformaFreela plataforma, Long conversaId, Long projetoId,
                                Collection<StatusMensagemCliente> statuses);

    @org.springframework.data.jpa.repository.Query(
        "select min(m.data) from MensagemClienteRegistro m where m.plataforma = ?1")
    java.time.LocalDateTime buscarInicioDosRegistros(PlataformaFreela plataforma);
}
