package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Interacao;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.model.enums.TipoServico;
import com.freelasatende.policy.OperationalSafetyPolicy;
import com.freelasatende.scheduler.PollingScheduler;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.service.interfaceServico.HistoricoService;
import com.freelasatende.service.interfaceServico.MarketplaceAdapter;
import com.freelasatende.service.interfaceServico.TelegramService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;

@Slf4j
@Service
@RequiredArgsConstructor
public class RevisaoLance99Service {
    private final Lance99Service lance99;
    private final AcaoPendenteRepository acoes;
    private final InteracaoRepository interacoes;
    private final MarketplaceAdapterRegistry registry;
    private final TabelaPrecoLanceService tabela;
    private final HistoricoService historico;
    private final TelegramService telegram;
    private final ObjectMapper mapper;
    private final PollingScheduler polling;
    private final OperationalSafetyPolicy policy;
    /** Sem media ainda: a mesma pagina so e relida depois de 6 h. */
    private final Map<Long, LocalDateTime> conferidas = new ConcurrentHashMap<>();

    @Value("${real.write.enabled:false}")
    private boolean escritaReal;

    @Value("${lance99.revisao-horas:24}")
    private int revisaoHoras = 24;

    public void revisar(LocalDateTime agora) {
        if (!escritaReal || !lance99.ativo(FREELAS_99) || !permiteRevisao()) {
            return;
        }
        conferidas.values().removeIf(em -> !em.isAfter(agora.minusHours(6)));
        var lote = new ArrayList<AcaoPendente>(20);
        for (int pagina = 0; lote.size() < 20; pagina++) {
            var candidatas = acoes.buscarLancesParaRevisar(FREELAS_99, agora.minusHours(72),
                agora.minusHours(revisaoHoras), PageRequest.of(pagina, 100));
            candidatas.stream().filter(acao -> !conferidas.containsKey(acao.getId()))
                .limit(20 - lote.size()).forEach(lote::add);
            if (candidatas.size() < 100) break;
        }
        for (var acao : lote) {
            conferidas.put(acao.getId(), agora);
            try {
                revisarAcao(acao, agora);
            } catch (Exception erro) {
                log.warn("Falha na revisao da acao {}: {}", acao.getId(), erro.getClass().getSimpleName());
                if (pediuConfirmacao(erro)) {
                    notificar("O 99Freelas pediu confirmação. Ciclo de revisão interrompido.");
                    return;
                }
            }
        }
    }

    private boolean permiteRevisao() {
        var modo = polling.getModoAtual();
        return modo != null && policy.allowsAutomaticClientSend(modo, escritaReal, false);
    }

    private void revisarAcao(AcaoPendente acao, LocalDateTime agora) throws Exception {
        var payload = mapper.readValue(acao.getPayloadJson(), PropostaPayload.class);
        var tipo = payload.getTipoServico();
        if (tipo == null) {
            acoes.reivindicarRevisaoDoLance(acao.getId(), agora);
            return;
        }
        var projeto = Projeto.builder().id(payload.getProjetoId()).idExterno(payload.getProjetoIdExterno())
            .titulo(payload.getTituloProjeto()).urlProjeto(payload.getUrlProjeto()).plataforma(FREELAS_99).build();
        MarketplaceAdapter adapter = registry.para(FREELAS_99);
        var pagina = adapter.lerPaginaLance(projeto);
        var media = pagina.media();
        if (media == null) {
            return;
        }
        tabela.registrarMedia(projeto.getId(), tipo, media);
        var atual = payload.getValorProposto();
        if (payload.getMediaMercado() != null || !pagina.temProposta() || pagina.ofertaAtual() == null
            || atual == null || pagina.ofertaAtual().compareTo(atual) != 0
            || interacoes.existsByPlataformaAndProjetoIdAndTipo(FREELAS_99, projeto.getId(),
                TipoInteracao.MENSAGEM_RECEBIDA)
            || acoes.countByPlataformaAndProjetoIdAndTipoAndStatusIn(FREELAS_99, projeto.getId(),
                TipoAcaoPendente.RESPONDER_CONVERSA, EnumSet.allOf(StatusAcaoPendente.class)) > 0) {
            acoes.reivindicarRevisaoDoLance(acao.getId(), agora);
            return;
        }

        var novo = CalculadoraLance.calcular(tipo, media, null, tabela.precoAtual(tipo), BigDecimal.valueOf(50)).valor();
        // A reivindicacao fica gravada mesmo se o envio perder a confirmacao.
        if (!permiteRevisao() || acoes.reivindicarRevisaoDoLance(acao.getId(), agora) != 1
            || novo.subtract(atual).abs().compareTo(atual.multiply(new BigDecimal("0.02"))) < 0) {
            return;
        }
        var proposta = Proposta.builder().projetoId(projeto.getId()).ofertaOriginal(atual).valorProposto(novo).mediaMercado(media)
            .prazoDias(payload.getPrazoDias()).tipoServico(tipo).mensagem(payload.getMensagem()).build();
        try {
            if (adapter.melhorarProposta(projeto, proposta) == null) {
                throw new IllegalStateException("Envio sem retorno");
            }
        } catch (Freelas99LancePayload.OfertaOriginalAlteradaException erro) {
            notificar("Revisão encerrada sem envio no 99Freelas. Oferta original alterada ou indisponível em "
                + projeto.getTitulo());
            return;
        } catch (RuntimeException erro) {
            if (FalhaDeEnvio.recuperavel(erro)) {
                acoes.liberarRevisaoDoLance(acao.getId());
                throw erro;
            }
            String aviso = "Ajuste de lance não confirmado no 99Freelas: " + projeto.getTitulo()
                + (pediuConfirmacao(erro) ? " (" + Lance99Service.PADRAO_SUSPEITO + ")" : "");
            registrar(acao, projeto, TipoInteracao.ERRO_SISTEMA, aviso);
            notificar(aviso);
            throw erro;
        }
        String aviso = "Lance ajustado no 99Freelas: " + projeto.getTitulo() + " | "
            + reais(atual) + " → " + reais(novo) + " (média do site: " + reais(media) + ")";
        registrar(acao, projeto, TipoInteracao.PROPOSTA_ENVIADA, aviso);
        notificar(aviso);
    }

    private boolean pediuConfirmacao(Throwable erro) {
        if (FalhaDeEnvio.tipo(erro) != MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL) {
            return false;
        }
        for (Throwable causa = erro; causa != null; causa = causa.getCause()) {
            String texto = String.valueOf(causa.getMessage()).toLowerCase(Locale.ROOT);
            if (texto.contains("padrao suspeito") || texto.contains("padrão suspeito")) {
                return true;
            }
        }
        return false;
    }

    private void registrar(AcaoPendente acao, Projeto projeto, TipoInteracao tipo, String aviso) {
        try {
            historico.registrarInteracao(Interacao.builder().plataforma(FREELAS_99).projetoId(projeto.getId())
                .projetoTitulo(projeto.getTitulo()).tipo(tipo).conteudo(aviso).modoUsado(acao.getModoOrigem()).build());
        } catch (Exception erro) {
            log.warn("Falha ao registrar historico da acao {}", acao.getId());
        }
    }

    public void atualizarTabela(LocalDateTime agora) {
        if (!lance99.ativo(FREELAS_99)) {
            return;
        }
        var mudancas = tabela.atualizarSemanal(agora);
        if (!mudancas.isEmpty()) {
            notificar(mudancas.stream().map(m -> nome(m.tipo()) + ": " + reais(m.de()) + " → "
                + reais(m.para()) + " (" + m.amostras() + " projetos)").collect(Collectors.joining("\n")));
        }
    }

    private String nome(TipoServico tipo) {
        return switch (tipo) {
            case AJUSTE -> "Ajuste";
            case SITE -> "Site";
            case AUTOMACAO -> "Automação";
            case SISTEMA -> "Sistema";
            case APLICATIVO -> "Aplicativo";
        };
    }

    private String reais(BigDecimal valor) {
        return String.format(Locale.forLanguageTag("pt-BR"), "R$ %,.2f", valor);
    }

    private void notificar(String aviso) {
        try {
            telegram.enviarNotificacao(aviso);
        } catch (Exception erro) {
            log.warn("Falha ao notificar revisao de lances no Telegram");
        }
    }
}
