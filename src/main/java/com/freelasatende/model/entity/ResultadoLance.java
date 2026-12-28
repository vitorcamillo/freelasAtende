package com.freelasatende.model.entity;

import com.freelasatende.model.enums.SituacaoLance;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.domain.Persistable;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "resultados_lance", indexes = @Index(name = "idx_resultados_envio", columnList = "enviado_em"))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResultadoLance implements Persistable<Long> {
    @Id
    @Column(name = "projeto_id")
    private Long projetoId;
    @Column(nullable = false)
    private String titulo;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal valor;
    @Column(precision = 12, scale = 2)
    private BigDecimal media;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SituacaoLance situacao;
    @Column(name = "enviado_em", nullable = false)
    private LocalDateTime enviadoEm;
    @Column(name = "conferido_em", nullable = false)
    private LocalDateTime conferidoEm;
    @Column(name = "encerrado_em")
    private LocalDateTime encerradoEm;
    @Column(nullable = false)
    private boolean respondido;

    // Com ID atribuido, um merge na criacao concorrente poderia reabrir um resultado final.
    @Transient
    private boolean persistido;

    public Long getId() { return projetoId; }
    public boolean isNew() { return !persistido; }

    @PostLoad
    @PostPersist
    void marcarPersistido() { persistido = true; }
}
