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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Locale;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;

@Service
@Slf4j
@RequiredArgsConstructor
public class Lance99Service {
    static final String JA_EXISTE = "Ja existe lance neste projeto";
    static final String PADRAO_SUSPEITO = "padrao suspeito";
    private final TabelaPrecoLanceService tabela;
    private final AcaoPendenteRepository acoes;
    private final MarketplaceAdapterRegistry registry;
    private final InteracaoRepository interacoes;

    @Value("${lance99.enabled:false}")
    private boolean enabled;
    @Value("${lance99.aprovacoes-iniciais:20}")
    private int aprovacoesIniciais = 20;
    @Value("${lance99.reserva-conexoes:50}")
    private int reservaConexoes = 50;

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
        TipoServico referencia = tipo == null ? TipoServico.SITE : tipo;
        var lance = CalculadoraLance.calcular(referencia, pagina.media(), pagina.duracaoMediaDias(),
            tabela.precoAtual(referencia), new BigDecimal("50"));
        String origem = lance.origem().startsWith("media")
            ? lance.origem().replace("media", String.format(Locale.forLanguageTag("pt-BR"),
                "media do site R$ %,.2f", lance.media()))
            : lance.origem().replace("tabela", "tabela para " + referencia + " (projeto ainda sem media)");
        return Proposta.builder().projetoId(projeto.getId()).valorProposto(lance.valor())
            .mediaMercado(lance.media()).prazoDias(lance.prazoDias()).tipoServico(tipo)
            .origemValor(origem).exigeAprovacao(exigeAprovacao(tipo)).build();
    }

    // A transicao para APROVADA ja foi confirmada no banco. Contar antes do GET
    // inclui a propria reserva e os envios de outras instancias ainda em curso.
    boolean temReservaParaEnvio() {
        try {
            long emEnvio = acoes.countByPlataformaAndTipoAndStatus(FREELAS_99,
                TipoAcaoPendente.ENVIAR_PROPOSTA, StatusAcaoPendente.APROVADA);
            var estoque = registry.para(FREELAS_99).obterConexoesDisponiveis();
            return emEnvio > 0 && estoque != null && estoque.getTotal() != null
                && estoque.getTotal() - emEnvio >= reservaConexoes;
        } catch (RuntimeException e) {
            log.warn("Falha ao revalidar reserva do lance: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    public boolean exigeAprovacao(TipoServico tipo) {
        try {
            if (tipo == null || acoes.contarLancesExecutados(FREELAS_99) < aprovacoesIniciais) {
                return true;
            }
            var estoque = registry.para(FREELAS_99).obterConexoesDisponiveis();
            if (estoque == null || estoque.getTotal() == null || estoque.getTotal() <= reservaConexoes) {
                return true;
            }
            LocalDateTime ontem = LocalDateTime.now().minusHours(24);
            return acoes.existsByPlataformaAndTipoAndStatusAndDataAtualizacaoAfterAndObservacaoUsuarioContainingIgnoreCase(
                FREELAS_99, TipoAcaoPendente.ENVIAR_PROPOSTA, StatusAcaoPendente.ERRO,
                ontem, PADRAO_SUSPEITO)
                || interacoes.existsByPlataformaAndTipoAndDataAfterAndConteudoContaining(
                    FREELAS_99, TipoInteracao.ERRO_SISTEMA, ontem, PADRAO_SUSPEITO);
        } catch (RuntimeException e) {
            log.warn("Consulta de aprovacao do lance falhou: {}", e.getClass().getSimpleName());
            return true;
        }
    }
}
