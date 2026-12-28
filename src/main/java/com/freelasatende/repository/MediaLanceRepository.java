package com.freelasatende.repository;

import com.freelasatende.model.entity.MediaLance;
import com.freelasatende.model.enums.TipoServico;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface MediaLanceRepository extends JpaRepository<MediaLance, Long> {

    Optional<MediaLance> findByProjetoId(Long projetoId);

    List<MediaLance> findByTipoAndColetadaEmGreaterThanEqual(TipoServico tipo, LocalDateTime inicio);
}
