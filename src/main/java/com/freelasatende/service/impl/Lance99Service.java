package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.entity.Proposta;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoServico;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.repository.InteracaoRepository;
import com.freelasatende.service.impl.AvisoPausaLance99.Motivo;
import com.freelasatende.service.interfaceServico.TelegramService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;

@Service
@Slf4j
@RequiredArgsConstructor
public class Lance99Service {
    static final String JA_EXISTE = "Ja existe lance neste projeto";
    static final String PADRAO_SUSPEITO = "padrao suspeito";
    private static final Duration PAUSA = Duration.ofMinutes(10);
    private final TabelaPrecoLanceService tabela;
    private final AcaoPendenteRepository acoes;
    private final MarketplaceAdapterRegistry registry;
    private final InteracaoRepository interacoes;
    private final ObjectProvider<TelegramService> telegram;
    private final AvisoPausaLance99 avisoPausa;

    @Value("${lance99.enabled:false}")
    private boolean enabled;
    @Value("${lance99.reserva-conexoes:50}")
    private int reservaConexoes = 50;
    private final AtomicInteger falhasDeLeitura = new AtomicInteger();
    private volatile LocalDateTime pausadoAte;

    public boolean ativo(PlataformaFreela plataforma) {
        return enabled && plataforma == FREELAS_99;
    }

    public Proposta sugerir(Projeto projeto) {
        var pagina = registry.para(FREELAS_99).lerPaginaLance(projeto);
        if (pagina.temProposta()) {
            throw new MarketplaceAdapterException(FREELAS_99, MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL, JA_EXISTE);
        }
        TipoServico tipo = ClassificadorTipoServico.classificar(projeto).orElse(null);
        if (tipo != null && pagina.media() != null) {
            try {
                tabela.registrarMedia(projeto.getId(), tipo, pagina.media());
            } catch (RuntimeException e) {
                log.warn("Falha ao registrar media do projeto {}: {}", projeto.getId(), e.getClass().getSimpleName());
            }
        }
        TipoServico referencia = ClassificadorTipoServico.referencia(projeto,
            pagina.media() != null && pagina.media().signum() > 0);
        var lance = CalculadoraLance.calcular(referencia, pagina.media(), pagina.duracaoMediaDias(),
            tabela.precoAtual(referencia), new BigDecimal("50"));
        String origem = lance.origem().startsWith("media")
            ? lance.origem().replace("media", String.format(Locale.forLanguageTag("pt-BR"),
                "media do site R$ %,.2f", lance.media()))
            : lance.origem().replace("tabela", "tabela para " + referencia + " (projeto ainda sem media)");
        return Proposta.builder().projetoId(projeto.getId()).valorProposto(lance.valor())
            .mediaMercado(lance.media()).prazoDias(lance.prazoDias()).tipoServico(tipo)
            .origemValor(origem).build();
    }

    // A transicao para APROVADA ja foi confirmada no banco. Contar antes do GET
    // inclui a propria reserva e os envios de outras instancias ainda em curso.
    boolean temReservaParaEnvio() {
        try {
            long emEnvio = acoes.countByPlataformaAndTipoAndStatus(FREELAS_99,
                TipoAcaoPendente.ENVIAR_PROPOSTA, StatusAcaoPendente.APROVADA);
            var estoque = registry.para(FREELAS_99).obterConexoesDisponiveis();
            if (emEnvio > 0 && estoque != null && estoque.getTotal() != null
                && estoque.getTotal() - emEnvio >= reservaConexoes && !padraoSuspeitoRecente()) {
                return true;
            }
        } catch (RuntimeException e) {
            log.warn("Falha ao revalidar reserva do lance: {}", e.getClass().getSimpleName());
        }
        pausadoAte = LocalDateTime.now().plus(PAUSA);
        return false;
    }

    /** Pausa de protecao da conta: nada e enviado nem perguntado; os projetos esperam a proxima checagem. */
    boolean pausado(PlataformaFreela plataforma) {
        if (!ativo(plataforma)) {
            return false;
        }
        LocalDateTime agora = LocalDateTime.now();
        if (pausadoAte != null && agora.isBefore(pausadoAte)) {
            return true;
        }
        boolean pausar = deveParar();
        pausadoAte = pausar ? agora.plus(PAUSA) : null;
        return pausar;
    }

    private Integer lerSaldo() {
        try {
            var estoque = registry.para(FREELAS_99).obterConexoesDisponiveis();
            if (estoque != null && estoque.getTotal() != null) return estoque.getTotal();
            log.warn("Lances pausados: estoque de conexoes nao lido");
        } catch (RuntimeException e) {
            log.warn("Lances pausados: consulta das travas falhou: {}", e.getClass().getSimpleName());
        }
        return null;
    }

    private boolean deveParar() {
        try {
            Integer saldo = lerSaldo();
            if (saldo == null) {
                if (falhasDeLeitura.incrementAndGet() >= 3) {
                    avisar(Motivo.SALDO_ILEGIVEL, "nao consigo ler o saldo de conexoes do site");
                }
                return true;
            }
            falhasDeLeitura.set(0);
            if (saldo <= reservaConexoes) {
                avisar(Motivo.RESERVA, "restam " + saldo + " conexoes, na reserva de " + reservaConexoes);
                return true;
            }
            return padraoSuspeitoRecente();
        } catch (RuntimeException e) {
            log.warn("Lances pausados: consulta das travas falhou: {}", e.getClass().getSimpleName());
            return true;
        }
    }

    private boolean padraoSuspeitoRecente() {
        LocalDateTime ontem = LocalDateTime.now().minusHours(24);
        boolean suspeito = acoes.existsByPlataformaAndTipoAndStatusAndDataAtualizacaoAfterAndObservacaoUsuarioContainingIgnoreCase(
            FREELAS_99, TipoAcaoPendente.ENVIAR_PROPOSTA, StatusAcaoPendente.ERRO,
            ontem, PADRAO_SUSPEITO)
            || interacoes.existsByPlataformaAndTipoAndDataAfterAndConteudoContaining(
                FREELAS_99, TipoInteracao.ERRO_SISTEMA, ontem, PADRAO_SUSPEITO);
        if (suspeito) {
            avisar(Motivo.PADRAO_SUSPEITO, "o site pediu confirmacao de padrao suspeito nas ultimas 24h");
        }
        return suspeito;
    }

    void avisarFalha(Projeto projeto, String detalhe) {
        try {
            String titulo = projeto.getTitulo() == null ? "projeto " + projeto.getId() : projeto.getTitulo();
            telegram.ifAvailable(t -> t.enviarNotificacao(
                "Lance nao enviado no 99Freelas: " + titulo + " | motivo: " + detalhe));
        } catch (RuntimeException e) {
            log.warn("Falha ao avisar lance nao enviado no Telegram");
        }
    }

    /** So informa, no maximo uma vez por dia e motivo: nao ha nada para responder. */
    private void avisar(Motivo tipo, String motivo) {
        log.warn("Lances pausados: {}", motivo);
        if (!avisoPausa.reservar(tipo, Instant.now())) {
            return;
        }
        try {
            telegram.ifAvailable(t -> t.enviarNotificacao("Lances do 99Freelas pausados: " + motivo
                + ". Voltam sozinhos quando normalizar; nao precisa responder."));
        } catch (RuntimeException e) {
            log.warn("Falha ao avisar pausa dos lances no Telegram");
        }
    }
}
