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
@Table(name = "medias_lance", indexes = @Index(name = "idx_lance_tipo_coleta", columnList = "tipo,coletada_em"))
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MediaLance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "projeto_id", nullable = false, unique = true)
    private Long projetoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TipoServico tipo;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal media;

    @Column(name = "coletada_em", nullable = false)
    private LocalDateTime coletadaEm;
}
