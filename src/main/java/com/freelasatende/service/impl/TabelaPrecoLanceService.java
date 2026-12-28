package com.freelasatende.service.impl;

import com.freelasatende.model.entity.MediaLance;
import com.freelasatende.model.entity.PrecoReferencia;
import com.freelasatende.model.enums.TipoServico;
import com.freelasatende.repository.MediaLanceRepository;
import com.freelasatende.repository.PrecoReferenciaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class TabelaPrecoLanceService {

    private final MediaLanceRepository medias;
    private final PrecoReferenciaRepository referencias;

    public record MudancaPreco(TipoServico tipo, BigDecimal de, BigDecimal para, int amostras) {}

    public void registrarMedia(Long projetoId, TipoServico tipo, BigDecimal media) {
        if (projetoId == null || tipo == null || media == null || media.signum() <= 0) {
            return;
        }

        var anterior = medias.findByProjetoId(projetoId);
        MediaLance registro = anterior.orElseGet(MediaLance::new);
        registro.setProjetoId(projetoId);
        registro.setTipo(tipo);
        registro.setMedia(media);
        registro.setColetadaEm(LocalDateTime.now());
        try {
            medias.saveAndFlush(registro);
        } catch (DataIntegrityViolationException e) {
            if (anterior.isPresent() || medias.findByProjetoId(projetoId).isEmpty()) {
                throw e;
            }
        }
    }

    public BigDecimal precoAtual(TipoServico tipo) {
        return precoAtual(tipo, referencias.findById(tipo).orElse(null));
    }

    private BigDecimal precoAtual(TipoServico tipo, PrecoReferencia referencia) {
        return (referencia == null ? tipo.precoInicial() : referencia.getValor()).max(tipo.piso());
    }

    public List<MudancaPreco> atualizarSemanal(LocalDateTime agora) {
        List<MudancaPreco> mudancas = new ArrayList<>();
        for (TipoServico tipo : TipoServico.values()) {
            try {
                atualizarTipo(tipo, agora, mudancas);
            } catch (RuntimeException e) {
                log.warn("Falha ao atualizar preco de {}", tipo, e);
            }
        }
        return mudancas;
    }

    private void atualizarTipo(TipoServico tipo, LocalDateTime agora, List<MudancaPreco> mudancas) {
        PrecoReferencia anterior = referencias.findById(tipo).orElse(null);
        if (anterior != null && anterior.getAtualizadoEm().isAfter(agora.minusDays(6))) { // folga: o cron semanal oscila em milissegundos
            return;
        }

        List<BigDecimal> valores = medias.findByTipoAndColetadaEmGreaterThanEqual(tipo, agora.minusDays(90))
            .stream()
            .filter(m -> !m.getColetadaEm().isAfter(agora))
            .map(MediaLance::getMedia)
            .sorted()
            .toList();
        int n = valores.size();
        if (n < 10) {
            return;
        }

        BigDecimal atual = precoAtual(tipo, anterior);
        BigDecimal mediana = valores.get((n - 1) / 2).add(valores.get(n / 2)).divide(BigDecimal.valueOf(2));
        BigDecimal novo = mediana.multiply(new BigDecimal("0.90"))
            .max(atual.multiply(new BigDecimal("0.85")))
            .min(atual.multiply(new BigDecimal("1.15")))
            .max(tipo.piso())
            .setScale(2, RoundingMode.HALF_UP);

        if (anterior == null) {
            referencias.inserir(tipo.name(), novo, n, agora);
        } else if (referencias.atualizarSeInalterado(tipo, novo, n, agora, anterior.getAtualizadoEm()) == 0) {
            return;
        }
        if (novo.compareTo(atual) != 0) {
            mudancas.add(new MudancaPreco(tipo, atual, novo, n));
        }
    }
}
