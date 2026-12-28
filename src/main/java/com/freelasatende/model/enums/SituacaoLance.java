package com.freelasatende.model.enums;

public enum SituacaoLance {
    ABERTO, GANHO, PERDIDO, CANCELADO, ENCERRADO;

    public boolean fim() {
        return this != ABERTO;
    }
}
