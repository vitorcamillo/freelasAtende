package com.freelasatende.scheduler;

import com.freelasatende.service.impl.RevisaoLance99Service;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;

@Slf4j
@Component
@RequiredArgsConstructor
public class Lance99Scheduler {
    private final PollingScheduler pollingScheduler;
    private final RevisaoLance99Service revisao;

    @Value("${scheduling.enabled:true}")
    private boolean schedulingEnabled;

    @Scheduled(fixedDelayString = "${lance99.verificacao-ms:1800000}",
        initialDelayString = "${lance99.verificacao-ms:1800000}")
    public void revisar() {
        try {
            if (schedulingEnabled && pollingScheduler.podeSincronizarInbox()
                && !pollingScheduler.sessaoEmCooldown(FREELAS_99)) {
                revisao.revisar(LocalDateTime.now());
            }
        } catch (Exception erro) {
            log.error("Falha na revisao de lances: {}", erro.getClass().getSimpleName());
        }
    }

    @Scheduled(cron = "0 0 9 * * MON", zone = "America/Sao_Paulo")
    public void atualizarTabela() {
        try {
            if (schedulingEnabled) {
                revisao.atualizarTabela(LocalDateTime.now());
            }
        } catch (Exception erro) {
            log.error("Falha na atualizacao da tabela: {}", erro.getClass().getSimpleName());
        }
    }
}
