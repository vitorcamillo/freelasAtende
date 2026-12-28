package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.ResultadoLance;
import com.freelasatende.model.enums.SituacaoLance;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.repository.ResultadoLanceRepository;
import com.freelasatende.service.interfaceServico.TelegramService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.model.enums.SituacaoLance.*;
import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;

@Service
@RequiredArgsConstructor
@Slf4j
public class ResultadoLance99Service {
    private final Lance99Service lance99;
    private final AcaoPendenteRepository acoes;
    private final ResultadoLanceRepository resultados;
    private final InteracaoRepository interacoes;
    private final MarketplaceAdapterRegistry registry;
    private final TelegramService telegram;
    private final ObjectMapper mapper;

    @Value("${lance99.perfil:}")
    private String perfil;

    public void conferir(LocalDateTime agora) {
        if (!lance99.ativo(FREELAS_99) || perfil == null || perfil.isBlank()) return;
        var pendentes = acoes.buscarLancesSemResultado(FREELAS_99, agora.minusDays(30),
            agora.minusHours(3), PageRequest.of(0, 10));
        for (var acao : pendentes) {
            try {
                conferir(acao, agora);
            } catch (Exception erro) {
                log.warn("Falha ao conferir lance: {}", erro.getClass().getSimpleName());
            }
        }
    }

    private void conferir(AcaoPendente acao, LocalDateTime agora) throws Exception {
        Long id = acao.getProjetoId();
        var existente = resultados.findById(id);
        if (existente.isPresent() && existente.get().getSituacao().fim()) return;
        boolean respondido = existente.map(ResultadoLance::isRespondido).orElse(false);
        ResultadoLance registro;
        SituacaoLance situacao;
        try {
            var payload = mapper.readValue(acao.getPayloadJson(), PropostaPayload.class);
            registro = existente.orElseGet(() -> criar(acao, payload, agora));
            respondido = interacoes.existsByPlataformaAndProjetoIdAndTipo(FREELAS_99, id,
                TipoInteracao.MENSAGEM_RECEBIDA);
            var projeto = Projeto.builder().id(id).plataforma(FREELAS_99).titulo(registro.getTitulo())
                .idExterno(payload.getProjetoIdExterno()).urlProjeto(payload.getUrlProjeto()).build();
            situacao = registry.para(FREELAS_99).lerSituacaoLance(projeto, perfil);
        } finally {
            // Mesmo uma pagina indisponivel deve respeitar o intervalo de tres horas.
            resultados.conferir(id, respondido, agora);
        }
        if (situacao.fim() && resultados.encerrar(id, situacao, agora) == 1 && situacao == GANHO) {
            avisar("Voce ganhou o projeto no 99Freelas: " + registro.getTitulo()
                + " | lance R$ " + registro.getValor().toPlainString());
        }
    }

    private ResultadoLance criar(AcaoPendente acao, PropostaPayload payload, LocalDateTime agora) {
        String titulo = payload.getTituloProjeto() == null ? acao.getTituloProjeto() : payload.getTituloProjeto();
        titulo = titulo.replaceFirst(" \\| Projeto$", "");
        return resultados.save(ResultadoLance.builder().projetoId(acao.getProjetoId())
            .titulo(titulo.substring(0, Math.min(255, titulo.length())))
            .valor(payload.getValorProposto()).media(payload.getMediaMercado()).situacao(ABERTO)
            .enviadoEm(acao.getDataAtualizacao()).conferidoEm(agora).build());
    }

    public void resumoSemanal(LocalDateTime agora) {
        var lista = resultados.findByEnviadoEmGreaterThanEqual(agora.minusDays(30));
        if (lista.isEmpty()) return;
        var totais = lista.stream().collect(groupingBy(ResultadoLance::getSituacao, counting()));
        avisar("""
            Lances do 99Freelas nos ultimos 30 dias: %d enviados
            Ganhos: %d | Perdidos: %d | Cancelados: %d | Encerrados sem vencedor visivel: %d | Em aberto: %d
            Clientes que responderam: %d
            Com media do site: %s
            Sem media (tabela): %s""".formatted(lista.size(), totais.getOrDefault(GANHO, 0L),
            totais.getOrDefault(PERDIDO, 0L), totais.getOrDefault(CANCELADO, 0L),
            totais.getOrDefault(ENCERRADO, 0L), totais.getOrDefault(ABERTO, 0L),
            lista.stream().filter(ResultadoLance::isRespondido).count(), desempenho(lista, true),
            desempenho(lista, false)));
    }

    private String desempenho(List<ResultadoLance> lista, boolean comMedia) {
        int ganhos = 0;
        int decididos = 0;
        for (var lance : lista) {
            if ((lance.getMedia() != null) != comMedia) continue;
            if (lance.getSituacao() == GANHO) ganhos++;
            if (lance.getSituacao() == GANHO || lance.getSituacao() == PERDIDO) decididos++;
        }
        return ganhos + " ganhos de " + decididos + " decididos";
    }

    private void avisar(String texto) {
        try {
            telegram.enviarNotificacao(texto);
        } catch (Exception erro) {
            log.warn("Falha ao enviar resultado: {}", erro.getClass().getSimpleName());
        }
    }
}
