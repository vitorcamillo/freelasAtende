package com.freelasatende.model.entity;

import com.freelasatende.model.enums.TipoServico;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "precos_referencia")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrecoReferencia {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TipoServico tipo;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal valor;

    @Column(nullable = false)
    private int amostras;

    @Column(name = "atualizado_em", nullable = false)
    private LocalDateTime atualizadoEm;
}
