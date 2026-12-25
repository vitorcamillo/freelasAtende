package com.freelasatende.service.impl;

public enum MarketplaceAdapterErrorType {
    PLATAFORMA_NAO_SUPORTADA,
    LIMITE_CONEXOES,
    OPERACAO_INDISPONIVEL,
    FALHA_AUTENTICACAO,
    FALHA_REDE,
    FALHA_PARSE,
    FALHA_ENVIO,
    /** O pedido de envio saiu e a resposta se perdeu: a mensagem pode ter chegado ao cliente. */
    ENVIO_INCERTO,
    CONVERSA_INACESSIVEL,
    FALHA_DESCONHECIDA
}
