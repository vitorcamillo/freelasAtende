package com.freelasatende.model.enums;

import java.math.BigDecimal;

/** Tipos de servico com piso (so o usuario altera) e preco inicial do lance, em reais. */
public enum TipoServico {
    AJUSTE("150", "250", 3),
    SITE("500", "900", 10),
    AUTOMACAO("600", "1200", 10),
    SISTEMA("2000", "3500", 30),
    APLICATIVO("3000", "5000", 45);

    private final BigDecimal piso;
    private final BigDecimal precoInicial;
    private final int prazoDias;

    TipoServico(String piso, String precoInicial, int prazoDias) {
        this.piso = new BigDecimal(piso);
        this.precoInicial = new BigDecimal(precoInicial);
        this.prazoDias = prazoDias;
    }

    public BigDecimal piso() { return piso; }
    public BigDecimal precoInicial() { return precoInicial; }
    public int prazoDias() { return prazoDias; }
}
