package com.freelasatende.service.impl;

import com.freelasatende.model.enums.PlataformaFreela;
import com.freelasatende.util.RedatorSegredos;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.nio.channels.UnresolvedAddressException;

final class FalhaDePost {
    private FalhaDePost() {}

    static MarketplaceAdapterException transporte(PlataformaFreela plataforma, boolean envio, Exception causa) {
        if (causa instanceof InterruptedException) Thread.currentThread().interrupt();
        boolean antes = causa instanceof ConnectException || causa instanceof UnknownHostException
            || causa instanceof HttpConnectTimeoutException || causa instanceof UnresolvedAddressException;
        return new MarketplaceAdapterException(plataforma, envio && !antes
            ? MarketplaceAdapterErrorType.ENVIO_INCERTO : MarketplaceAdapterErrorType.FALHA_REDE,
            "Falha no transporte " + plataforma + ": " + RedatorSegredos.mensagemSegura(causa));
    }

    static MarketplaceAdapterException processo(PlataformaFreela plataforma, boolean post, boolean antes) {
        if (post && !antes) return incerto(plataforma);
        return new MarketplaceAdapterException(plataforma, MarketplaceAdapterErrorType.FALHA_REDE,
            "Falha no transporte HTTP " + plataforma);
    }

    static MarketplaceAdapterException incerto(PlataformaFreela plataforma) {
        return new MarketplaceAdapterException(plataforma, MarketplaceAdapterErrorType.ENVIO_INCERTO,
            "Envio sem confirmacao em " + plataforma);
    }

    static void verificarStatus(PlataformaFreela plataforma, int status) {
        if (status >= 500 || status < 200 || (status >= 300 && status < 400)) throw incerto(plataforma);
    }
}
