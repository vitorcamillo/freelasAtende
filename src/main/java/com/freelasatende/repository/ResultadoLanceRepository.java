package com.freelasatende.repository;

import com.freelasatende.model.entity.ResultadoLance;
import com.freelasatende.model.enums.SituacaoLance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface ResultadoLanceRepository extends JpaRepository<ResultadoLance, Long> {
    List<ResultadoLance> findByEnviadoEmGreaterThanEqual(LocalDateTime de);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update ResultadoLance r set r.situacao = ?2, r.encerradoEm = ?3, r.conferidoEm = ?3 "
        + "where r.projetoId = ?1 and r.situacao = com.freelasatende.model.enums.SituacaoLance.ABERTO")
    int encerrar(Long id, SituacaoLance situacao, LocalDateTime agora);

    @Modifying(clearAutomatically = true)
    @Transactional
    @Query("update ResultadoLance r set r.respondido = ?2, r.conferidoEm = ?3 "
        + "where r.projetoId = ?1 and r.situacao = com.freelasatende.model.enums.SituacaoLance.ABERTO")
    void conferir(Long id, boolean respondido, LocalDateTime agora);
}
