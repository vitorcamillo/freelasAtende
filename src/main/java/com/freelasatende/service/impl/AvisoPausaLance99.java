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
    enum Motivo {
        RESERVA(1), SALDO_ILEGIVEL(2), PADRAO_SUSPEITO(3);

        private final int id;
        Motivo(int id) { this.id = id; }
    }

    private final JdbcTemplate db;

    @PostConstruct
    void preparar() {
        db.execute("CREATE TABLE IF NOT EXISTS aviso_pausa_lance99 (id INT PRIMARY KEY, ultimo_ms BIGINT)");
        for (Motivo motivo : Motivo.values()) preparar(motivo.id);
    }

    private void preparar(int id) {
        if (db.queryForObject("SELECT COUNT(*) FROM aviso_pausa_lance99 WHERE id = ?", Integer.class, id) > 0) {
            return;
        }
        try {
            db.update("INSERT INTO aviso_pausa_lance99 (id) VALUES (?)", id);
        } catch (DuplicateKeyException e) {
            // Outra instancia inicializou a linha simultaneamente.
        }
    }

    // Confirma a reserva antes do Telegram, mesmo se a transacao do lance for revertida.
    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 10)
    public boolean reservar(Motivo motivo, Instant agora) {
        return db.update("UPDATE aviso_pausa_lance99 SET ultimo_ms = ? WHERE id = ? "
            + "AND (ultimo_ms IS NULL OR ultimo_ms <= ?)",
            agora.toEpochMilli(), motivo.id, agora.minus(Duration.ofHours(24)).toEpochMilli()) == 1;
    }
}
