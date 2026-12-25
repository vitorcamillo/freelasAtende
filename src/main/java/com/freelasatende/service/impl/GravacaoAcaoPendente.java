package com.freelasatende.service.impl;

import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.repository.AcaoPendenteRepository;
import com.freelasatende.util.RedatorSegredos;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;

/**
 * Gravacoes da acao que so valem no status esperado. O banco decide; a entidade em memoria so
 * recebe os valores novos quando o UPDATE pegou a linha, porque com Open EntityManager in View
 * um flush posterior dela regravaria o status antigo por cima de uma acao ja tratada.
 */
@Slf4j
final class GravacaoAcaoPendente {

    private GravacaoAcaoPendente() {
    }

    /** Troca rascunho e observacao de uma acao ainda PENDENTE. */
    static boolean rascunho(
        AcaoPendenteRepository repositorio, AcaoPendente acao, String payloadJson, String observacao
    ) {
        LocalDateTime agora = LocalDateTime.now();
        if (repositorio.atualizarRascunhoPendente(acao.getId(), payloadJson, observacao, agora) == 0) {
            return false;
        }
        acao.setPayloadJson(payloadJson);
        acao.setObservacaoUsuario(observacao);
        acao.setDataAtualizacao(agora);
        return true;
    }

    /** Encerra uma acao ainda PENDENTE. */
    static boolean encerrar(
        AcaoPendenteRepository repositorio, AcaoPendente acao, StatusAcaoPendente destino, String observacao
    ) {
        LocalDateTime agora = LocalDateTime.now();
        if (repositorio.encerrarPendente(acao.getId(), destino, observacao, agora) == 0) {
            return false;
        }
        acao.setStatus(destino);
        acao.setObservacaoUsuario(observacao);
        acao.setDataAtualizacao(agora);
        return true;
    }

    /** Encerra uma acao ainda PENDENTE cujo payload continua igual ao que foi lido. */
    static boolean encerrarIntocada(
        AcaoPendenteRepository repositorio, AcaoPendente acao, StatusAcaoPendente destino, String observacao
    ) {
        LocalDateTime agora = LocalDateTime.now();
        if (repositorio.encerrarPendenteIntocada(acao.getId(), acao.getPayloadJson(), destino, observacao, agora) == 0) {
            return false;
        }
        acao.setStatus(destino);
        acao.setObservacaoUsuario(observacao);
        acao.setDataAtualizacao(agora);
        return true;
    }

    /**
     * Devolve para a fila a acao que esta execucao reivindicou. O UPDATE explicito e necessario:
     * a entidade foi carregada como PENDENTE, e o save() dela omitiria o status "sem mudanca".
     */
    static void devolver(AcaoPendenteRepository repositorio, AcaoPendente acao) {
        LocalDateTime agora = LocalDateTime.now();
        repositorio.transicaoAtomicaDeStatus(
            acao.getId(), StatusAcaoPendente.APROVADA, StatusAcaoPendente.PENDENTE, agora);
        acao.setStatus(StatusAcaoPendente.PENDENTE);
        acao.setDataAtualizacao(agora);
        repositorio.save(acao);
    }

    /** Muda o status so se a acao ainda estiver no status de origem. */
    static boolean transicao(
        AcaoPendenteRepository repositorio, AcaoPendente acao, StatusAcaoPendente origem, StatusAcaoPendente destino
    ) {
        LocalDateTime agora = LocalDateTime.now();
        if (repositorio.transicaoAtomicaDeStatus(acao.getId(), origem, destino, agora) == 0) {
            return false;
        }
        acao.setStatus(destino);
        acao.setDataAtualizacao(agora);
        return true;
    }

    /**
     * Registro feito depois que a mensagem ja saiu. Uma falha aqui so vai para o log: se virasse
     * falha de envio, a acao voltaria para a fila e o cliente receberia a mensagem duas vezes.
     */
    static void aposEnvio(AcaoPendente acao, String passo, Runnable registro) {
        try {
            registro.run();
        } catch (RuntimeException e) {
            log.error("Acao {} enviada, mas falhou ao {}: {}", acao.getId(), passo, RedatorSegredos.mensagemSegura(e), e);
        }
    }

    /** Payload que esta no banco agora; cai para o da entidade quando a linha nao foi encontrada. */
    static String payloadAtual(AcaoPendenteRepository repositorio, AcaoPendente acao) {
        String gravado = repositorio.buscarPayload(acao.getId());
        return gravado == null ? acao.getPayloadJson() : gravado;
    }
}
