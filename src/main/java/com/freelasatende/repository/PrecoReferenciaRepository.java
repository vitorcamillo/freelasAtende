package com.freelasatende.repository;

import com.freelasatende.model.entity.PrecoReferencia;
import com.freelasatende.model.enums.TipoServico;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface PrecoReferenciaRepository extends JpaRepository<PrecoReferencia, TipoServico> {

    // Com id atribuido, save poderia fazer merge sobre a referencia de outra instancia.
    @Modifying
    @Transactional
    @Query(value = """
        insert into precos_referencia (tipo, valor, amostras, atualizado_em)
        values (?1, ?2, ?3, ?4)
        """, nativeQuery = true)
    void inserir(String tipo, BigDecimal valor, int amostras, LocalDateTime agora);

    @Modifying
    @Transactional
    @Query("""
        update PrecoReferencia p set p.valor = ?2, p.amostras = ?3, p.atualizadoEm = ?4
        where p.tipo = ?1 and p.atualizadoEm = ?5
        """)
    int atualizarSeInalterado(TipoServico tipo, BigDecimal novoValor, int amostras,
                              LocalDateTime agora, LocalDateTime atualizadoEmAnterior);
}
