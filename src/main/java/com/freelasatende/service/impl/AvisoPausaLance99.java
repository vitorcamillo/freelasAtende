package com.freelasatende.service.impl;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

@Component
@RequiredArgsConstructor
class AvisoPausaLance99 {
    private final JdbcTemplate db;

    @PostConstruct
    void preparar() {
        db.execute("CREATE TABLE IF NOT EXISTS aviso_pausa_lance99 (id INT PRIMARY KEY, ultimo_ms BIGINT)");
        if (db.queryForObject("SELECT COUNT(*) FROM aviso_pausa_lance99 WHERE id = 1", Integer.class) > 0) {
            return;
        }
        try {
            db.update("INSERT INTO aviso_pausa_lance99 (id) VALUES (1)");
        } catch (DuplicateKeyException e) {
            // Outra instancia inicializou a linha simultaneamente.
        }
    }

    // Confirma a reserva antes do Telegram, mesmo se a transacao do lance for revertida.
    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 10)
    public boolean reservar(Instant agora) {
        return db.update("UPDATE aviso_pausa_lance99 SET ultimo_ms = ? WHERE id = 1 "
            + "AND (ultimo_ms IS NULL OR ultimo_ms <= ?)",
            agora.toEpochMilli(), agora.minus(Duration.ofHours(24)).toEpochMilli()) == 1;
    }
}
