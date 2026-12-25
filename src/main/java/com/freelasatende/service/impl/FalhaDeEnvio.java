package com.freelasatende.service.impl;

import java.util.Locale;

/**
 * Le a falha de um envio ao cliente e responde o que decide o destino da acao: se a mensagem
 * com certeza nao saiu, se pode ter saido e se vale tentar de novo.
 */
final class FalhaDeEnvio {

    static final String CONFERIR_ANTES_DE_REENVIAR =
        "Envio sem confirmacao da plataforma: confira a conversa la antes de reenviar.";

    private FalhaDeEnvio() {
    }

    /** Tipo da primeira falha de marketplace na cadeia de causas. */
    static MarketplaceAdapterErrorType tipo(Throwable erro) {
        for (Throwable atual = erro; atual != null; atual = atual.getCause()) {
            if (atual instanceof MarketplaceAdapterException marketplace) {
                return marketplace.getType();
            }
        }
        return MarketplaceAdapterErrorType.FALHA_DESCONHECIDA;
    }

    /** O pedido saiu e a resposta se perdeu: reenviar sem conferir pode duplicar a mensagem. */
    static boolean incerto(Throwable erro) {
        return tipo(erro) == MarketplaceAdapterErrorType.ENVIO_INCERTO;
    }

    static boolean limiteRemoto(Throwable erro) {
        return tipo(erro) == MarketplaceAdapterErrorType.LIMITE_CONEXOES;
    }

    /** A sessao da plataforma caiu: nada saiu e o mesmo envio funciona depois do login. */
    static boolean sessao(Throwable erro) {
        for (Throwable atual = erro; atual != null; atual = atual.getCause()) {
            if (atual instanceof MarketplaceAdapterException marketplace && sessaoRecusada(marketplace)) {
                return true;
            }
        }
        return false;
    }

    /** Certeza de que nada saiu e de que repetir pode funcionar (sessao, rede, limite, texto velho). */
    static boolean recuperavel(Throwable erro) {
        if (incerto(erro)) {
            return false;
        }
        for (Throwable atual = erro; atual != null; atual = atual.getCause()) {
            if (atual instanceof LimiteDiarioLocalException) {
                // Nada foi enviado e o limite renova amanha.
                return true;
            }
        }
        MarketplaceAdapterErrorType tipo = tipo(erro);
        return tipo == MarketplaceAdapterErrorType.FALHA_REDE
            || tipo == MarketplaceAdapterErrorType.LIMITE_CONEXOES
            || sessao(erro)
            || recusadaAntesDoEnvio(erro);
    }

    /** Certeza de que nada saiu, mesmo quando repetir nao adianta. */
    static boolean nadaSaiu(Throwable erro) {
        MarketplaceAdapterErrorType tipo = tipo(erro);
        return recuperavel(erro)
            || tipo == MarketplaceAdapterErrorType.PLATAFORMA_NAO_SUPORTADA
            || tipo == MarketplaceAdapterErrorType.OPERACAO_INDISPONIVEL
            || tipo == MarketplaceAdapterErrorType.CONVERSA_INACESSIVEL;
    }

    private static boolean sessaoRecusada(MarketplaceAdapterException erro) {
        if (erro.getType() == MarketplaceAdapterErrorType.FALHA_AUTENTICACAO) {
            return true;
        }
        String mensagem = minusculas(erro.getMessage());
        return erro.getType() == MarketplaceAdapterErrorType.FALHA_ENVIO
            && (mensagem.contains("http 401")
                || mensagem.contains("http 403")
                || mensagem.contains("acesso negado")
                || mensagem.contains("não possui autorização")
                || mensagem.contains("nao possui autorizacao"));
    }

    /** Recusas do proprio sistema na conferencia que antecede o envio. */
    private static boolean recusadaAntesDoEnvio(Throwable erro) {
        String mensagem = minusculas(erro == null ? null : erro.getMessage());
        return mensagem.contains("confirmar a ultima mensagem")
            || mensagem.contains("confirmar a última mensagem")
            || mensagem.contains("resposta desatualizada")
            || mensagem.contains("rascunho desatualizado");
    }

    private static String minusculas(String texto) {
        return texto == null ? "" : texto.toLowerCase(Locale.ROOT);
    }
}
