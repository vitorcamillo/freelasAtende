package com.freelasatende.repository;

import com.freelasatende.model.entity.AcaoPendente;
import com.freelasatende.model.entity.ResultadoLance;
import com.freelasatende.model.enums.ModoSistema;
import com.freelasatende.model.enums.StatusAcaoPendente;
import com.freelasatende.model.enums.TipoAcaoPendente;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.util.List;

import static com.freelasatende.model.enums.PlataformaFreela.FREELAS_99;
import static com.freelasatende.model.enums.SituacaoLance.*;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@ActiveProfiles("test")
class ResultadoLanceRepositoryTest {
    @Autowired private ResultadoLanceRepository resultados;
    @Autowired private AcaoPendenteRepository acoes;
    private final LocalDateTime agora = LocalDateTime.now().withNano(0);

    @Test
    void filtraPorIntervaloEEncerraUmaVez() {
        for (long id = 1; id <= 5; id++) {
            var envio = agora.minusDays(id == 3 ? 31 : 1);
            acoes.saveAndFlush(AcaoPendente.builder().projetoId(id).plataforma(FREELAS_99)
                .tipo(TipoAcaoPendente.ENVIAR_PROPOSTA).status(StatusAcaoPendente.EXECUTADA)
                .modoOrigem(ModoSistema.REGULAR).tituloProjeto("Loja").resumo("Lance")
                .payloadJson("{\"prazoDias\":7}").dataCriacao(envio)
                .dataAtualizacao(envio).build());
            if (id < 5) {
                resultados.saveAndFlush(ResultadoLance.builder().projetoId(id).titulo("Loja")
                    .valor(BigDecimal.TEN).situacao(ABERTO).enviadoEm(envio)
                    .conferidoEm(agora.minusHours(id)).build());
            }
        }
        assertEquals(1, resultados.encerrar(1L, GANHO, agora.minusHours(4)));
        assertEquals(0, resultados.encerrar(1L, PERDIDO, agora));
        resultados.conferir(1L, true, agora);
        var ganho = resultados.findById(1L).orElseThrow();
        assertEquals(GANHO, ganho.getSituacao());
        assertEquals(agora.minusHours(4), ganho.getEncerradoEm());
        assertEquals(ganho.getEncerradoEm(), ganho.getConferidoEm());
        var pendentes = acoes.buscarLancesSemResultado(FREELAS_99,
            agora.minusHours(3), PageRequest.of(0, 10));
        assertEquals(List.of(5L, 4L, 3L), pendentes.stream().map(AcaoPendente::getProjetoId).toList());
    }

    @Test
    void criaTabelaComIndice() throws Exception {
        try (var conexao = DriverManager.getConnection("jdbc:h2:mem:public;MODE=MySQL;DATABASE_TO_LOWER=TRUE")) {
            var db = new JdbcTemplate(new SingleConnectionDataSource(conexao, true));
            for (String tabela : List.of("acoes_pendentes", "propostas", "aprendizados")) {
                db.execute("CREATE TABLE " + tabela + " (id BIGINT PRIMARY KEY)");
            }
            var classe = Class.forName("com.freelasatende.config.DatabaseSchemaInitializer");
            ReflectionTestUtils.invokeMethod(classe, "criarEsquemaLances", db);
            db.execute("""
                INSERT INTO resultados_lance (projeto_id, titulo, valor, situacao, enviado_em, conferido_em, respondido)
                VALUES (1, 'Loja', 10, 'ABERTO', NOW(), NOW(), FALSE)
                """);
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM information_schema.index_columns "
                + "WHERE table_name = 'resultados_lance' AND column_name = 'enviado_em'", Integer.class));
        }
    }
}
