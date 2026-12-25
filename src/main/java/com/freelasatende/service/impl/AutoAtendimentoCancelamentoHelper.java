package com.freelasatende.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Interacao;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.NivelAutonomia;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.HistoricoService;
import com.freelasatende.service.interfaceServico.TelegramService;
import com.freelasatende.util.RedatorSegredos;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.HashSet;

@Slf4j
final class AutoAtendimentoCancelamentoHelper {

    interface Hooks {
        void registrarInteracao(
            PlataformaFreela plataforma,
            Long projetoId,
            String tituloProjeto,
            TipoInteracao tipo,
            String conteudo,
            ModoSistema modo
        );

        void notificarAcaoPendente(AcaoPendente acao);
    }

    private final AcaoPendenteRepository acaoPendenteRepository;
    private final TelegramService telegramService;
    private final ObjectMapper objectMapper;
    private final Hooks hooks;

    AutoAtendimentoCancelamentoHelper(
        HistoricoService historicoService,
        AcaoPendenteRepository acaoPendenteRepository,
        TelegramService telegramService,
        ObjectMapper objectMapper,
        Hooks hooks
    ) {
        this.acaoPendenteRepository = acaoPendenteRepository;
        this.telegramService = telegramService;
        this.objectMapper = objectMapper;
        this.hooks = hooks;
    }

    void cancelarPropostasAntigas(int dias) {
        try {
            log.info("Iniciando rotina de cashback de conexões...");
            LocalDateTime agora = LocalDateTime.now();
            List<Interacao> enviadas = acaoPendenteRepository.buscarPropostasParaCancelamento(
                PlataformaFreela.FREELAS_99, agora.minusDays(60), agora.minusDays(dias),
                TipoInteracao.PROPOSTA_ENVIADA, TipoInteracao.MENSAGEM_RECEBIDA,
                TipoAcaoPendente.CANCELAR_PROPOSTA, StatusAcaoPendente.PENDENTE, PageRequest.of(0, 20));

            record Projeto(PlataformaFreela plataforma, Long id) {}
            var projetos = new HashSet<Projeto>();
            int pendentes = 0;
            for (Interacao enviada : enviadas) {
                Long projetoId = enviada.getProjetoId();
                if (!projetos.add(new Projeto(enviada.getPlataforma(), projetoId))) {
                    continue;
                }
                AcaoPendente acao = criarAcaoPendenteCancelamento(enviada, dias);
                pendentes++;
                hooks.registrarInteracao(enviada.getPlataforma(), projetoId, enviada.getProjetoTitulo(), TipoInteracao.CONVERSA_ARQUIVADA,
                    "Cancelamento sugerido por inatividade; aguardando aprovacao humana", ModoSistema.REGULAR);
                hooks.notificarAcaoPendente(acao);
            }

            if (pendentes > 0) {
                telegramService.enviarNotificacao("Cashback: " + pendentes + " propostas antigas viraram pendencia de cancelamento.");
            } else {
                log.info("Nenhuma proposta antiga pendente de cancelamento.");
            }

        } catch (Exception e) {
            log.error("Erro no cashback de conexões: {}", RedatorSegredos.mensagemSegura(e));
        }
    }

    private AcaoPendente criarAcaoPendenteCancelamento(Interacao enviada, int dias) throws JsonProcessingException {
        String motivo = "Sem resposta do cliente ha mais de " + dias + " dias";
        return acaoPendenteRepository.save(AcaoPendente.builder()
            .plataforma(enviada.getPlataforma())
            .projetoId(enviada.getProjetoId())
            .tipo(TipoAcaoPendente.CANCELAR_PROPOSTA)
            .status(StatusAcaoPendente.PENDENTE)
            .modoOrigem(ModoSistema.REGULAR)
            .tituloProjeto(enviada.getProjetoTitulo())
            .resumo("Revisar cancelamento de proposta antiga | " + motivo)
            .payloadJson(objectMapper.writeValueAsString(CancelamentoPayload.builder()
                .plataforma(enviada.getPlataforma())
                .projetoId(enviada.getProjetoId())
                .projetoIdExterno(PlataformaProjetoHelper.plataformaOuPadrao(enviada.getPlataforma()).idExterno(enviada.getProjetoId()))
                .tituloProjeto(enviada.getProjetoTitulo())
                .motivo(motivo)
                .nivelAutonomia(NivelAutonomia.PERGUNTA_DONO)
                .entendimentoIa("Proposta antiga sem resposta detectada; IA sugere revisar cancelamento para recuperar conexao.")
                .informacoesConfirmadas(List.of(
                    "Projeto: " + AutoAtendimentoTextHelper.valorTexto(enviada.getProjetoTitulo()),
                    motivo
                ))
                .informacoesPendentes(List.of("Confirmar se ainda vale aguardar resposta do cliente."))
                .sabeFazer(List.of("identificar proposta antiga", "sugerir cancelamento seguro", "manter decisao pendente"))
                .duvidasInternas(List.of("confirmar se ainda vale aguardar resposta do cliente"))
                .perguntasParaCliente(List.of())
                .riscosDecisao(List.of("cancelar cedo demais pode perder oportunidade em andamento"))
                .proximaAcaoSugerida("Aprovar cancelamento ou manter proposta ativa.")
                .perguntaParaUsuario("Quer cancelar esta proposta antiga ou ainda vale esperar?")
                .regraAprendizadoSugerida("Proposta antiga sem resposta deve virar revisao humana antes de cancelar.")
                .build()))
            .dataCriacao(LocalDateTime.now())
            .dataAtualizacao(LocalDateTime.now())
            .build());
    }
}
