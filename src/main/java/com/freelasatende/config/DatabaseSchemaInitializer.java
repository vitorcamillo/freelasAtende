package com.freelasatende.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
class DatabaseSchemaInitializer implements ApplicationRunner {

    private static final Pattern IDENTIFICADOR_SQL_SEGURO = Pattern.compile("[A-Za-z0-9_]+");
    /**
     * Teto de espera por lock de metadados do MySQL para esta sessao.
     *
     * <p>Causa real de deploy travado (medido em producao): durante o rolling
     * update, o container ANTIGO ainda esta no ar e conectado ao mesmo MySQL
     * enquanto o container NOVO sobe. Um {@code ALTER TABLE} sem lock timeout
     * fica preso INDEFINIDAMENTE esperando o lock de metadados liberar — e o
     * container novo nunca chega a abrir a porta 8080, o healthcheck falha
     * apos ~3min e o Coolify faz rollback. Com o timeout, a tentativa falha
     * rapido e o {@code isAlteracaoNecessaria} abaixo evita re-executar o
     * ALTER quando o schema ja esta correto (caso mais comum).</p>
     */
    private static final int LOCK_WAIT_TIMEOUT_SEGUNDOS = 10;

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    // ApplicationRunner roda depois da ativacao dos agendadores. O esquema obrigatorio
    // precisa existir antes disso, e qualquer falha deve interromper o boot.
    @PostConstruct
    void prepararLances() throws SQLException {
        if (!isMySql()) {
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            var db = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            db.execute("SET SESSION lock_wait_timeout = " + LOCK_WAIT_TIMEOUT_SEGUNDOS);
            criarEsquemaLances(db);
        }
    }

    static void criarEsquemaLances(JdbcTemplate db) {
        db.execute("""
            CREATE TABLE IF NOT EXISTS resultados_lance (
                projeto_id BIGINT PRIMARY KEY,
                titulo VARCHAR(255) NOT NULL,
                valor DECIMAL(12,2) NOT NULL,
                media DECIMAL(12,2) NULL,
                situacao VARCHAR(20) NOT NULL,
                enviado_em DATETIME(6) NOT NULL,
                conferido_em DATETIME(6) NOT NULL,
                encerrado_em DATETIME(6) NULL,
                respondido BOOLEAN NOT NULL,
                INDEX idx_resultados_envio (enviado_em)
            )
            """);
        adicionarColunaSeAusente(db, "acoes_pendentes", "lance_revisado_em",
            "ALTER TABLE acoes_pendentes ADD COLUMN lance_revisado_em DATETIME(6) NULL");
        adicionarColunaSeAusente(db, "propostas", "prazo_dias",
            "ALTER TABLE propostas ADD COLUMN prazo_dias INT NULL");
        adicionarColunaSeAusente(db, "aprendizados", "chave_origem",
            "ALTER TABLE aprendizados ADD COLUMN chave_origem VARCHAR(160) NULL UNIQUE");
        db.execute("""
            CREATE TABLE IF NOT EXISTS medias_lance (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                projeto_id BIGINT NOT NULL UNIQUE,
                tipo VARCHAR(20) NOT NULL,
                media DECIMAL(12,2) NOT NULL,
                coletada_em DATETIME(6) NOT NULL,
                INDEX idx_lance_tipo_coleta (tipo, coletada_em)
            )
            """);
        db.execute("""
            CREATE TABLE IF NOT EXISTS precos_referencia (
                tipo VARCHAR(20) PRIMARY KEY,
                valor DECIMAL(12,2) NOT NULL,
                amostras INT NOT NULL,
                atualizado_em DATETIME(6) NOT NULL
            )
            """);
    }

    private static void adicionarColunaSeAusente(JdbcTemplate db, String tabela, String coluna, String sql) {
        if (db.queryForList("SELECT column_name FROM information_schema.columns "
            + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
            String.class, tabela, coluna).isEmpty()) {
            db.execute(sql);
        }
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!isMySql()) {
            return;
        }

        jdbcTemplate.execute("SET SESSION lock_wait_timeout = " + LOCK_WAIT_TIMEOUT_SEGUNDOS);

        if (isColunaDiferenteDoEsperado("projetos", "subcategoria", "text")) {
            executarAlterComTimeout("ALTER TABLE projetos MODIFY subcategoria TEXT", "projetos.subcategoria");
        }
        for (String tabela : tabelasComColunaPlataforma()) {
            if (!IDENTIFICADOR_SQL_SEGURO.matcher(tabela).matches()) {
                throw new IllegalStateException("Identificador de tabela inesperado no schema: " + tabela);
            }
            if (isColunaDiferenteDoEsperado(tabela, "plataforma", "varchar")
                || isTamanhoColunaMenorQue(tabela, "plataforma", 40)) {
                executarAlterComTimeout(
                    "ALTER TABLE `" + tabela + "` MODIFY plataforma VARCHAR(40)", tabela + ".plataforma");
            }
        }
        criarIndiceSeAusente("interacoes", "idx_interacoes_projeto_tipo_data",
            "ALTER TABLE interacoes ADD INDEX idx_interacoes_projeto_tipo_data "
                + "(projeto_id, tipo, data), ALGORITHM=INPLACE, LOCK=NONE");
        criarIndiceSeAusente("interacoes", "idx_interacoes_tipo_data",
            "ALTER TABLE interacoes ADD INDEX idx_interacoes_tipo_data "
                + "(tipo, data), ALGORITHM=INPLACE, LOCK=NONE");
        criarIndiceSeAusente("interacoes", "idx_interacoes_plataforma_projeto_tipo",
            "ALTER TABLE interacoes ADD INDEX idx_interacoes_plataforma_projeto_tipo "
                + "(plataforma, projeto_id, tipo), ALGORITHM=INPLACE, LOCK=NONE");
        criarIndiceSeAusente("interacoes", "idx_interacoes_tipo_conteudo",
            "ALTER TABLE interacoes ADD INDEX idx_interacoes_tipo_conteudo "
                + "(tipo, conteudo(255)), ALGORITHM=INPLACE, LOCK=NONE");
        // acoes_pendentes so tinha a chave primaria: as tres consultas abaixo varriam a tabela
        // inteira (110 MB por causa do payload_json) centenas de milhares de vezes. Medido em
        // producao 18/10/2026: 718 GiB lidos do arquivo em 14 dias, o maior leitor do MySQL
        // compartilhado do servidor e do SSD de todos os apps. data_criacao fecha o indice
        // para o ORDER BY ... DESC sair dele, sem filesort.
        criarIndiceSeAusente("acoes_pendentes", "idx_acoes_plataforma_projeto_tipo_status",
            "ALTER TABLE acoes_pendentes ADD INDEX idx_acoes_plataforma_projeto_tipo_status "
                + "(plataforma, projeto_id, tipo, status, data_criacao), ALGORITHM=INPLACE, LOCK=NONE");
        criarIndiceSeAusente("acoes_pendentes", "idx_acoes_plataforma_conversa_tipo_status",
            "ALTER TABLE acoes_pendentes ADD INDEX idx_acoes_plataforma_conversa_tipo_status "
                + "(plataforma, conversa_id, tipo, status, data_criacao), ALGORITHM=INPLACE, LOCK=NONE");
        criarIndiceSeAusente("acoes_pendentes", "idx_acoes_status",
            "ALTER TABLE acoes_pendentes ADD INDEX idx_acoes_status (status), "
                + "ALGORITHM=INPLACE, LOCK=NONE");
        // Ultima acao por plataforma/tipo/status, sem projeto nem conversa: os indices acima tem
        // essas colunas no meio e nao atendem. Medido em 3,5 dias: 16 milhoes de linhas lidas em
        // 1.466 chamadas. data_atualizacao no fim evita o filesort do ORDER BY ... DESC LIMIT 1.
        criarIndiceSeAusente("acoes_pendentes", "idx_acoes_plataforma_tipo_status_atualizacao",
            "ALTER TABLE acoes_pendentes ADD INDEX idx_acoes_plataforma_tipo_status_atualizacao "
                + "(plataforma, tipo, status, data_atualizacao), ALGORITHM=INPLACE, LOCK=NONE");
        // mensagens_cliente_registro so tinha a chave primaria. O fingerprint fica fora de
        // proposito: projeto ou conversa ja reduz a busca a poucas linhas, e assim dois indices
        // atendem as consultas com e sem fingerprint.
        criarIndiceSeAusente("mensagens_cliente_registro", "idx_mensagens_plataforma_projeto_status",
            "ALTER TABLE mensagens_cliente_registro ADD INDEX idx_mensagens_plataforma_projeto_status "
                + "(plataforma, projeto_id, status), ALGORITHM=INPLACE, LOCK=NONE");
        criarIndiceSeAusente("mensagens_cliente_registro", "idx_mensagens_plataforma_conversa_status",
            "ALTER TABLE mensagens_cliente_registro ADD INDEX idx_mensagens_plataforma_conversa_status "
                + "(plataforma, conversa_id, status), ALGORITHM=INPLACE, LOCK=NONE");
        criarIndiceUnicoProjetosSeAusente();
        criarIndiceSeAusente("interacoes", "idx_interacoes_data",
            "ALTER TABLE interacoes ADD INDEX idx_interacoes_data "
                + "(data), ALGORITHM=INPLACE, LOCK=NONE");
        log.info("Schema MySQL verificado: textos longos e marketplaces adicionais suportados");
    }

    /**
     * Roda o ALTER e, se travar por lock (outro container do rolling deploy
     * segurando a tabela), registra e segue sem derrubar o boot — o schema ja
     * atendia na versao anterior e o proximo boot tenta de novo.
     */
    private void executarAlterComTimeout(String sql, String descricao) {
        try {
            jdbcTemplate.execute(sql);
        } catch (Exception e) {
            log.warn("Nao foi possivel migrar {} agora (provavel lock de outro container do rolling "
                + "deploy); seguindo o boot, o schema sera reavaliado no proximo start: {}",
                descricao, e.getMessage());
        }
    }

    private void criarIndiceSeAusente(String tabela, String nome, String sql) {
        List<String> indices = jdbcTemplate.queryForList(
            "SELECT INDEX_NAME FROM information_schema.statistics "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?",
            String.class, tabela, nome);
        if (indices.isEmpty()) {
            executarAlterComTimeout(sql, tabela + "." + nome);
        }
    }

    /**
     * Restricao unica (plataforma, id_externo) em projetos: impede que duas
     * threads/instancias gravem o mesmo projeto externo duas vezes
     * (ACHADO-FA-CONC-02-1). Antes de criar, conta duplicatas existentes: se
     * houver, NAO cria (o ALTER falharia) e registra WARN com a contagem, sem
     * expor dados dos projetos; a deduplicacao fica como acao manual do
     * operador e o boot segue com o comportamento anterior.
     */
    private void criarIndiceUnicoProjetosSeAusente() {
        String nome = "uk_projetos_plataforma_id_externo";
        List<String> indices = jdbcTemplate.queryForList(
            "SELECT INDEX_NAME FROM information_schema.statistics "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?",
            String.class, "projetos", nome);
        if (!indices.isEmpty()) {
            return;
        }
        List<Long> duplicatas = jdbcTemplate.queryForList(
            "SELECT COUNT(*) FROM (SELECT plataforma, id_externo FROM projetos "
                + "WHERE plataforma IS NOT NULL AND id_externo IS NOT NULL "
                + "GROUP BY plataforma, id_externo HAVING COUNT(*) > 1) duplicadas",
            Long.class);
        long totalDuplicatas = duplicatas.isEmpty() ? 0 : duplicatas.get(0);
        if (totalDuplicatas > 0) {
            log.warn("Indice unico {} nao criado: {} combinacao(oes) de plataforma/id externo "
                    + "duplicada(s) na tabela projetos; deduplicar manualmente e reiniciar para recriar o indice.",
                nome, totalDuplicatas);
            return;
        }
        executarAlterComTimeout(
            "ALTER TABLE projetos ADD UNIQUE INDEX " + nome + " (plataforma, id_externo), "
                + "ALGORITHM=INPLACE, LOCK=NONE",
            "projetos." + nome);
    }

    private boolean isColunaDiferenteDoEsperado(String tabela, String coluna, String tipoEsperado) {
        List<String> tipos = jdbcTemplate.queryForList(
            "SELECT DATA_TYPE FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
            String.class, tabela, coluna);
        return tipos.isEmpty() || !tipoEsperado.equalsIgnoreCase(tipos.get(0));
    }

    private boolean isTamanhoColunaMenorQue(String tabela, String coluna, int minimo) {
        List<Integer> tamanhos = jdbcTemplate.queryForList(
            "SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
            Integer.class, tabela, coluna);
        return !tamanhos.isEmpty() && tamanhos.get(0) != null && tamanhos.get(0) < minimo;
    }

    private List<String> tabelasComColunaPlataforma() {
        return jdbcTemplate.queryForList(
            "SELECT DISTINCT table_name FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND column_name = ?",
            String.class,
            "plataforma"
        );
    }

    private boolean isMySql() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            String productName = connection.getMetaData().getDatabaseProductName();
            return productName != null && productName.toLowerCase().contains("mysql");
        }
    }
}
