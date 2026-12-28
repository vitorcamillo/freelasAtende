package com.freelasatende.service.impl;

import com.freelasatende.model.dto.ConversaResumo;
import com.freelasatende.model.dto.MensagemConversa;
import com.freelasatende.model.entity.Aprendizado;
import com.freelasatende.model.enums.*;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.AprendizadoRepository;
import com.freelasatende.repository.MensagemClienteRegistroRepository;
import com.freelasatende.util.AnonimizadorTexto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
@Slf4j
@RequiredArgsConstructor
public class AprendizadoConversaService {
    private static final int LOTE = 60;
    /** 2020: valores menores sao ids que a plataforma devolve no lugar da data. */
    private static final long DATA_REAL_MINIMA = 1_577_836_800_000L;
    private final AprendizadoRepository aprendizados;
    private final MensagemClienteRegistroRepository registros;
    private final AcaoPendenteRepository acoes;

    public void aprender(ConversaResumo conversa, List<MensagemConversa> mensagens) {
        if (conversa == null || conversa.getIdConversa() == null || mensagens == null) return;
        var visiveis = mensagens.stream().filter(Objects::nonNull)
            .filter(m -> !Boolean.TRUE.equals(m.getSistema()) && !Boolean.TRUE.equals(m.getExcluida()))
            .toList();
        // Data real ou id sequencial (Workana) ordenam; ausente, zero ou misturado, vale a ordem da pagina.
        long reais = visiveis.stream().filter(m -> dataReal(m.getDataCriacaoMillis())).count();
        if (reais == visiveis.size() || (reais == 0 && visiveis.stream()
            .allMatch(m -> m.getDataCriacaoMillis() != null && m.getDataCriacaoMillis() > 0))) {
            visiveis = visiveis.stream().sorted(Comparator.comparing(MensagemConversa::getDataCriacaoMillis)).toList();
        }
        if (visiveis.isEmpty()) return;
        var plataforma = PlataformaFreela.normalizar(conversa.getPlataforma());
        // O envio pode estar visível na plataforma antes do registro ENVIADA.
        if (acoes.existsByPlataformaAndConversaIdAndStatusAndDataAtualizacaoGreaterThanEqual(
            plataforma, conversa.getIdConversa(), StatusAcaoPendente.APROVADA,
            LocalDateTime.now().minusMinutes(ModoEnsinamentoPolicyServiceImpl.JANELA_APROVACAO_EM_CURSO_MINUTOS))) return;
        Long projeto = plataforma.idInterno(plataforma.idExterno(conversa.getIdProjeto()));
        boolean respondeu = visiveis.stream().anyMatch(m -> Boolean.FALSE.equals(m.getEnviadaPorMim()));
        // Texto igual a um rascunho do bot nunca e palavra do dono. Envio sem confirmacao termina em ERRO com o
        // rascunho PENDENTE ou DESCARTADA, e mesmo assim a mensagem pode estar na conversa.
        var enviadas = registros.buscarPreviews(plataforma, conversa.getIdConversa(), projeto,
            List.of(StatusMensagemCliente.ENVIADA))
            .stream().map(AnonimizadorTexto::chave).filter(s -> !s.isEmpty()).toList();
        var rascunhos = registros.buscarPreviews(plataforma, conversa.getIdConversa(), projeto,
            List.of(StatusMensagemCliente.SIMULADA,
                StatusMensagemCliente.PENDENTE, StatusMensagemCliente.DESCARTADA))
            .stream().map(AnonimizadorTexto::chave).filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.toSet());
        String prefixo = "plataforma:" + plataforma.key() + "|conversa:" + conversa.getIdConversa() + "|mensagem:";
        Set<String> existentes = Set.of();
        var inicioRegistros = registros.buscarInicioDosRegistros(plataforma);
        // Conversa aberta por um envio registrado: tudo o que o bot disse nela tambem tem registro.
        String abertura = AnonimizadorTexto.chave(visiveis.get(0).getTexto());
        boolean abertaPeloBot = Boolean.TRUE.equals(visiveis.get(0).getEnviadaPorMim()) && enviadas.stream().anyMatch(p -> coincide(p, abertura));
        for (int i = 0; i < visiveis.size(); i++) {
            if (i % LOTE == 0) {
                var lote = visiveis.subList(i, Math.min(i + LOTE, visiveis.size()));
                existentes = aprendizados.buscarChavesExistentes(lote.stream()
                    .map(m -> prefixo + m.getId()).toList());
            }
            var m = visiveis.get(i);
            if (!Boolean.TRUE.equals(m.getEnviadaPorMim()) || m.getId() == null) continue;
            String origem = prefixo + m.getId();
            if (existentes.contains(origem)) continue;
            boolean abordagem = i == 0 && respondeu;
            // Sem registro de envio daquela epoca nao da para saber se foi o bot ou o dono.
            if (!abordagem && !abertaPeloBot && !depoisDe(inicioRegistros, m.getDataCriacaoMillis())) continue;
            String chave = AnonimizadorTexto.chave(m.getTexto());
            if (!abordagem && (rascunhos.contains(chave) || enviadas.stream().anyMatch(p -> coincide(p, chave)))) continue;
            String texto = AnonimizadorTexto.mascarar(m.getTexto(), conversa.getNomeCliente());
            if (!AnonimizadorTexto.ensinavel(texto)) continue;
            var data = !dataReal(m.getDataCriacaoMillis()) ? LocalDateTime.now()
                : LocalDateTime.ofInstant(Instant.ofEpochMilli(m.getDataCriacaoMillis()), ZoneId.systemDefault());
            var item = Aprendizado.builder().chaveOrigem(origem).projetoId(projeto)
                .tituloProjeto(conversa.getNomeProjeto()).textoReescrito(texto).data(data)
                .foiAprovado(true).motivoAprendizado(MotivoAprendizado.BOM_TOM)
                .statusRegra(StatusRegraAprendida.CONFIRMADA)
                .tipoAcao(abordagem ? TipoAcaoPendente.ENVIAR_PERGUNTA : TipoAcaoPendente.RESPONDER_CONVERSA)
                .origemFeedback(abordagem ? ExemplosAprendidosService.ORIGEM_ABORDAGEM
                    : ExemplosAprendidosService.ORIGEM_PROPRIA).build();
            try {
                aprendizados.save(item);
            } catch (DataIntegrityViolationException concorrencia) {
                log.debug("Registro de aprendizado concorrente ignorado");
            }
        }
    }

    private static boolean dataReal(Long millis) {
        return millis != null && millis > DATA_REAL_MINIMA;
    }

    private boolean depoisDe(LocalDateTime inicio, Long millis) {
        return inicio != null && dataReal(millis)
            && LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).isAfter(inicio);
    }

    private boolean coincide(String a, String b) {
        return a.equals(b) || a.regionMatches(0, b, 0, 200)
            || (Math.min(a.length(), b.length()) >= 40 && (a.contains(b) || b.contains(a)));
    }
}
