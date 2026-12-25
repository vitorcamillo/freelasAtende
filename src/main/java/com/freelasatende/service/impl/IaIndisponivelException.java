package com.freelasatende.service.impl;

/**
 * A IA nao respondeu (provedor fora, conta sem credito, resposta vazia). Nao e uma decisao sobre
 * o projeto: ele continua sem conclusao e o agendador precisa saber, para alertar o operador.
 */
class IaIndisponivelException extends RuntimeException {

    IaIndisponivelException(String mensagem, Throwable causa) {
        super(mensagem, causa);
    }

    static boolean naCadeia(Throwable erro) {
        for (Throwable atual = erro; atual != null; atual = atual.getCause()) {
            if (atual instanceof IaIndisponivelException) {
                return true;
            }
        }
        return false;
    }
}
