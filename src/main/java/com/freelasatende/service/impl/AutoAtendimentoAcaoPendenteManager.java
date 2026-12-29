package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.util.TomLance99;
import com.freelasatende.model.dto.ConversaResumo;
import com.freelasatende.model.dto.QualidadeRascunhoDTO;
import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import com.freelasatende.model.enums.TipoInteracao;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.service.interfaceServico.MensagemClienteGuardService;
import com.freelasatende.service.interfaceServico.QualidadeRascunhoService;
import com.freelasatende.service.interfaceServico.TelegramService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.Optional;

@Slf4j
@RequiredArgsConstructor
class AutoAtendimentoAcaoPendenteManager {

    interface Hooks {
        void registrarInteracao(
            PlataformaFreela plataforma,
            Long projetoId,
            String tituloProjeto,
            TipoInteracao tipo,
            String conteudo,
            ModoSistema modo
        );
    }

    private final AcaoPendenteRepository acaoPendenteRepository;
    private final ObjectMapper objectMapper;
    private final MensagemClienteGuardService mensagemClienteGuardService;
    private final QualidadeRascunhoService qualidadeRascunhoService;
    private final TelegramService telegramService;
    private final TelegramMessageFormatter telegramMessageFormatter;
    private final Hooks hooks;

    synchronized AcaoPendente criarOuRecuperarAcaoProjeto(
        Projeto projeto,
        TipoAcaoPendente tipo,
        String resumo,
        String payloadJson,
        String textoCliente,
        ModoSistema modo
    ) {
        PlataformaFreela plataforma = PlataformaProjetoHelper.plataformaOuPadrao(projeto);
        Optional<AcaoPendente> existente = acaoPendenteRepository
            .findFirstByPlataformaAndProjetoIdAndStatusOrderByDataCriacaoDesc(
                plataforma,
                projeto.getId(),
                StatusAcaoPendente.PENDENTE
            )
            .map(Optional::of)
            .orElse(Optional.empty());
        if (existente.isPresent()) {
            return existente.get();
        }

        validarERegistrarMensagem(plataforma, projeto.getId(), null, tipo, textoCliente, modo, projeto.getTitulo());

        return acaoPendenteRepository.save(AcaoPendente.builder()
            .plataforma(plataforma)
            .projetoId(projeto.getId())
            .tipo(tipo)
            .status(StatusAcaoPendente.PENDENTE)
            .modoOrigem(modo)
            .tituloProjeto(projeto.getTitulo())
            .resumo(resumo)
            .payloadJson(payloadJson)
            .dataCriacao(LocalDateTime.now())
            .dataAtualizacao(LocalDateTime.now())
            .build());
    }

    synchronized AcaoPendente criarOuRecuperarAcaoConversa(
        ConversaResumo conversa,
        String resumo,
        String payloadJson,
        String textoCliente,
        ModoSistema modo
    ) {
        PlataformaFreela plataforma = PlataformaProjetoHelper.plataformaOuPadrao(conversa.getPlataforma());
        Optional<AcaoPendente> existente = acaoPendenteRepository
            .findFirstByPlataformaAndConversaIdAndTipoAndStatusOrderByDataCriacaoDesc(
                plataforma,
                conversa.getIdConversa(),
                TipoAcaoPendente.RESPONDER_CONVERSA,
                StatusAcaoPendente.PENDENTE
            )
            .map(Optional::of)
            .orElse(Optional.empty());
        if (existente.isPresent()) {
            return existente.get();
        }

        String motivoBloqueio = validarERegistrarMensagem(
            plataforma,
            conversa.getIdProjeto(),
            conversa.getIdConversa(),
            TipoAcaoPendente.RESPONDER_CONVERSA,
            textoCliente,
            modo,
            conversa.getNomeProjeto()
        );
        if (motivoBloqueio == null) {
            return criarAcaoConversa(plataforma, conversa, resumo, payloadJson, modo);
        }
        return criarAcaoConversa(plataforma, conversa,
            "⚠️ Rascunho da IA barrado: " + motivoBloqueio + ". Escreva a resposta ou peça outra à IA.",
            AutoAtendimentoPayloadHelper.barrarRascunhoPayload(objectMapper, payloadJson, motivoBloqueio),
            modo);
    }

    private AcaoPendente criarAcaoConversa(
        PlataformaFreela plataforma,
        ConversaResumo conversa,
        String resumo,
        String payloadJson,
        ModoSistema modo
    ) {
        return acaoPendenteRepository.save(AcaoPendente.builder()
            .plataforma(plataforma)
            .projetoId(conversa.getIdProjeto())
            .conversaId(conversa.getIdConversa())
            .tipo(TipoAcaoPendente.RESPONDER_CONVERSA)
            .status(StatusAcaoPendente.PENDENTE)
            .modoOrigem(modo)
            .tituloProjeto(conversa.getNomeProjeto())
            .resumo(resumo)
            .payloadJson(payloadJson)
            .dataCriacao(LocalDateTime.now())
            .dataAtualizacao(LocalDateTime.now())
            .build());
    }

    synchronized AcaoPendente criarOuRecuperarAcaoConversaRevisaoHumana(
        ConversaResumo conversa,
        String resumo,
        String payloadJson,
        ModoSistema modo
    ) {
        PlataformaFreela plataforma = PlataformaProjetoHelper.plataformaOuPadrao(conversa.getPlataforma());
        Optional<AcaoPendente> existente = acaoPendenteRepository
            .findFirstByPlataformaAndConversaIdAndTipoAndStatusOrderByDataCriacaoDesc(
                plataforma,
                conversa.getIdConversa(),
                TipoAcaoPendente.RESPONDER_CONVERSA,
                StatusAcaoPendente.PENDENTE
            )
            .map(Optional::of)
            .orElse(Optional.empty());
        if (existente.isPresent()) {
            return existente.get();
        }

        hooks.registrarInteracao(
            plataforma,
            conversa.getIdProjeto(),
            conversa.getNomeProjeto(),
            TipoInteracao.REAVALIACAO_SOLICITADA,
            "Rascunho de conversa preservado para revisao humana mesmo apos reprovação de qualidade.",
            modo
        );

        return criarAcaoConversa(plataforma, conversa, resumo, payloadJson, modo);
    }

    void notificarAcaoPendente(AcaoPendente acao) {
        String textoCliente = AutoAtendimentoPayloadHelper.extrairMensagemPayloadSeguro(objectMapper, acao.getPayloadJson());
        boolean conversa = acao != null && acao.getTipo() == TipoAcaoPendente.RESPONDER_CONVERSA;
        if (textoCliente.isBlank() && !conversa && acao.getTipo() != TipoAcaoPendente.CANCELAR_PROPOSTA) {
            log.warn(
                "Acao pendente {} nao sera notificada no Telegram porque nao possui texto ao cliente.",
                acao != null ? acao.getId() : null
            );
            return;
        }
        if (textoCliente.isBlank() && conversa) {
            // Conversa sem rascunho automatico ainda deve chegar ao operador para decisao
            // manual (Refazer/Robotico); o formatter exibe a mensagem do cliente (gatilho).
            log.info(
                "Acao pendente {} de conversa sem rascunho da IA; notificando operador para decisao manual.",
                acao.getId()
            );
        }
        String nomeCliente = AutoAtendimentoPayloadHelper.extrairNomeClientePayloadSeguro(objectMapper, acao.getPayloadJson());
        String mensagem = AcaoPendenteNotificationFormatter.montarMensagem(
            acao,
            textoCliente,
            nomeCliente,
            AutoAtendimentoPayloadHelper.lerPayloadSeguro(objectMapper, acao.getPayloadJson()),
            telegramMessageFormatter
        );

        Long telegramMessageId = telegramService.enviarAcaoPendenteComBotoes(
            telegramMessageFormatter.limitNotification(mensagem),
            acao.getId()
        );
        registrarMensagemTelegramDaAcao(acao, telegramMessageId);
    }

    void apagarMensagemTelegramDaAcao(AcaoPendente acao) {
        Long telegramMessageId = AutoAtendimentoPayloadHelper.extrairTelegramMessageIdPayloadSeguro(
            objectMapper,
            acao != null ? acao.getPayloadJson() : null
        );
        if (telegramMessageId == null || telegramMessageId <= 0) {
            return;
        }
        telegramService.apagarMensagemDaConta(telegramMessageId);
    }

    /** Registra o rascunho e devolve o motivo do bloqueio, ou null quando ele pode seguir. */
    String validarERegistrarMensagem(
        PlataformaFreela plataforma,
        Long projetoId,
        Long conversaId,
        TipoAcaoPendente tipo,
        String textoCliente,
        ModoSistema modo,
        String tituloProjeto
    ) {
        MensagemClienteGuardService.ContextoMensagemCliente contexto =
            new MensagemClienteGuardService.ContextoMensagemCliente(
                plataforma,
                projetoId,
                conversaId,
                tipo,
                false
            );
        MensagemClienteGuardService.ValidacaoRascunho validacao =
            mensagemClienteGuardService.validarRascunho(contexto, textoCliente);

        QualidadeRascunhoDTO qualidade = qualidadeRascunhoService.avaliar(
            TomLance99.paraAvaliar(plataforma, tipo, textoCliente),
            validacao.resultado().name(),
            validacao.motivo()
        );
        if (validacao.permitido() && qualidade.bloqueante()) {
            validacao = new MensagemClienteGuardService.ValidacaoRascunho(
                com.freelasatende.model.enums.ResultadoValidacaoMensagem.BLOQUEADO_TOM_SISTEMA,
                "Qualidade operacional exige revisao: " + qualidade.getComentario(),
                validacao.fingerprint(),
                validacao.textoPreview()
            );
        }

        mensagemClienteGuardService.registrarRascunho(contexto, textoCliente, validacao);
        if (validacao.permitido()) {
            return null;
        }

        String motivo = validacao.motivo() != null ? validacao.motivo() : validacao.resultado().name();
        hooks.registrarInteracao(contexto.plataforma(), projetoId, tituloProjeto, TipoInteracao.MENSAGEM_ERRO,
            "Mensagem ao cliente exige revisao antes de envio: " + motivo, modo);
        return motivo;
    }

    void descartarRascunhosPendentes(AcaoPendente acao) {
        if (acao == null) {
            return;
        }
        MensagemClienteGuardService.ContextoMensagemCliente contexto =
            new MensagemClienteGuardService.ContextoMensagemCliente(
                acao.getPlataforma(),
                acao.getProjetoId(),
                acao.getConversaId(),
                acao.getTipo(),
                true
            );
        mensagemClienteGuardService.descartarRascunhosPendentes(contexto);
    }

    private void registrarMensagemTelegramDaAcao(AcaoPendente acao, Long telegramMessageId) {
        if (acao == null || telegramMessageId == null || telegramMessageId <= 0) {
            return;
        }
        try {
            // Sobre o payload que esta no banco: o operador pode ter reescrito o card pelo dashboard.
            for (int tentativa = 0; tentativa < 3; tentativa++) {
                String lido = GravacaoAcaoPendente.payloadAtual(acaoPendenteRepository, acao);
                String novo = AutoAtendimentoPayloadHelper.registrarTelegramMessageIdPayload(
                    objectMapper, lido, telegramMessageId);
                if (acaoPendenteRepository.registrarTelegram(acao.getId(), lido, novo, LocalDateTime.now()) > 0) {
                    acao.setPayloadJson(novo);
                    return;
                }
                if (acaoPendenteRepository.buscarStatus(acao.getId()) != StatusAcaoPendente.PENDENTE) return;
            }
            log.warn("Conflito ao registrar message_id Telegram da acao {}", acao.getId());
        } catch (Exception e) {
            log.debug("Nao foi possivel registrar message_id Telegram da acao {}: {}", acao.getId(), e.getMessage());
        }
    }
}
