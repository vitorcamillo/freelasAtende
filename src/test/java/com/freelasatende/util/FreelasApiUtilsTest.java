package com.freelasatende.util;

import com.freelasatende.model.dto.ConexoesDisponiveis;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FreelasApiUtilsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void deveDecodificarJsonUrlEncodedDasApisInternas() throws Exception {
        JsonNode root = FreelasApiUtils.decodeUrlEncodedJson(
            objectMapper,
            "%7B%22status%22%3A%7B%22id%22%3A1%7D%2C%22result%22%3A%7B%22texto%22%3A%22ok%22%7D%7D"
        );

        assertEquals(1, root.path("status").path("id").asInt());
        assertEquals("ok", root.path("result").path("texto").asText());
    }

    @Test
    void deveGerarBodyFormComDuploEncodingParaMensagemConversa() throws Exception {
        String body = FreelasApiUtils.encodeDoubleFormData(
            objectMapper,
            new LinkedHashMap<>(Map.of("idConversa", 12345L, "texto", "ola mundo"))
        );

        assertEquals("data=", body.substring(0, 5));
        JsonNode payload = objectMapper.readTree(java.net.URLDecoder.decode(
            java.net.URLDecoder.decode(body.substring(5), java.nio.charset.StandardCharsets.UTF_8),
            java.nio.charset.StandardCharsets.UTF_8
        ));
        assertEquals(12345L, payload.path("idConversa").asLong());
        assertEquals("ola mundo", payload.path("texto").asText());
    }

    @Test
    void deveExtrairPessoaLogadaDoHtml() {
        Long id = FreelasApiUtils.extractLoggedPersonId(
            "<script>var cfg={ID_PESSOA:269409};</script>"
        );

        assertEquals(269409L, id);
    }

    @Test
    void deveIdentificarMensagemPropriaPeloFreelancerDaConversa() {
        assertTrue(FreelasApiUtils.isOwnConversationMessage(
            269409L,
            999999L,
            269409L,
            1613360L
        ));
    }

    @Test
    void deveIdentificarMensagemDoClientePeloClienteDaConversa() {
        assertFalse(FreelasApiUtils.isOwnConversationMessage(
            1613360L,
            1613360L,
            269409L,
            1613360L
        ));
    }

    @Test
    void deveExtrairEstoqueDeConexoesDoHtml() {
        String html = """
            <div>
              <strong>300 conexoes renovaveis</strong>
              <strong>558 conexoes nao expiram</strong>
              <p>858 conexoes disponiveis</p>
            </div>
            """;

        ConexoesDisponiveis estoque = FreelasApiUtils.extractConnectionStock(html);

        assertNotNull(estoque);
        assertEquals(858, estoque.getTotal());
        assertEquals(300, estoque.getRenovaveis());
        assertEquals(558, estoque.getNaoExpiraveis());
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"757, 757", "1.024, 1024", "0, 0", "'', null", "1.02, null", "'7,5', null"})
    void saldoDoPainelVemDoNumeroDisponivel(String numero, Integer esperado) {
        assertEquals(esperado, FreelasApiUtils.extractDashboardBalance("<p> <b>Conexões disponíveis:</b> " + numero
            + " </p><p>247 conexões restantes de um total de 360. 510 conexões não expiráveis.</p>").getTotal());
    }

    @Test
    void painelSemCartaoNaoTemSaldo() {
        assertNull(FreelasApiUtils.extractDashboardBalance(null).getTotal());
        assertNull(FreelasApiUtils.extractDashboardBalance("<p>510 conexões não expiráveis.</p>").getTotal());
    }

    private static final String HISTORICO = """
        <p>Total de conexões adicionadas: 939 Balanço geral de conexões: 37 conexões usadas</p>
        <table><tr><th>Data</th><th>Origem</th><th>Conexões</th><th>Total no Estoque</th></tr>
        %s
        <tr><td>01/12/2026 10:00:00</td><td>Bônus</td><td>10 conexões adicionadas</td><td>480</td></tr></table>
        """;

    @Test
    void saldoVemDaPrimeiraLinhaDoHistoricoReal() {
        String linha = "<tr><td>28/12/2026 03:56:15</td><td>Reembolso de Projeto Projeto: #716245</td>"
            + "<td>1 conexão adicionada</td><td>499</td></tr>";
        assertEquals(499, FreelasApiUtils.extractConnectionStock(HISTORICO.formatted(linha)).getTotal());
    }

    @Test
    void saldoVemDoTextoRealDaPaginaSemDependerDeTabela() {
        String pagina = """
            <div>Quantidade de registros: 1794 Total de conexões adicionadas: 939 Total de conexões usadas: 976
            Balanço geral de conexões: 37 conexões usadas</div>
            <div>Data Origem Conexões Total no Estoque</div>
            <div>28/12/2026 03:56:15 Reembolso de Projeto Projeto: #716245 1 conexão adicionada 499</div>
            <div>26/12/2026 22:30:05 Reembolso de Projeto Projeto: #807325 1 conexão adicionada 498</div>
            <div>01/12/2026 10:00:00 Bônus 10 conexões adicionadas 480</div>
            """;
        assertEquals(499, FreelasApiUtils.extractConnectionStock(pagina).getTotal());
        assertNull(FreelasApiUtils.extractConnectionStock(
            pagina.replace("adicionada 499", "adicionada")).getTotal());
        assertNull(FreelasApiUtils.extractConnectionStock("<div>Total no Estoque</div>").getTotal());
    }

    @Test
    void saldoUsaNumeroFinalDoMovimento() {
        String texto = "Total no Estoque 28/12/2026 1 conexão adicionada 42 499 27/12/2026 2 conexões usadas 497";
        assertEquals(499, FreelasApiUtils.extractConnectionStock(texto).getTotal());
    }

    @Test
    void paginacaoNaoViraSaldoDoUnicoMovimento() {
        String texto = "Total no Estoque 28/12/2026 1 conexão adicionada ";
        assertNull(FreelasApiUtils.extractConnectionStock(texto + "1 2 3").getTotal());
        assertNull(FreelasApiUtils.extractConnectionStock(texto + "<footer>4 5 6</footer>").getTotal());
        assertEquals(499, FreelasApiUtils.extractConnectionStock(texto + "499 1 2 3").getTotal());
    }

    @Test
    void quantidadeDeOutraAdicaoNaoViraSaldo() {
        String texto = "Total no Estoque 28/12/2026 1 conexão adicionada 10 conexões adicionadas";
        assertEquals(499, FreelasApiUtils.extractConnectionStock(texto + " 499").getTotal());
        assertNull(FreelasApiUtils.extractConnectionStock(texto).getTotal());
    }

    @Test
    void saldoAceitaMovimentoDeUso() {
        String linha = "<tr><td>28/12/2026 03:56:15</td><td>Projeto: #1</td><td>2 conexões usadas</td><td>48</td></tr>";
        assertEquals(48, FreelasApiUtils.extractConnectionStock(HISTORICO.formatted(linha)).getTotal());
    }

    @Test
    void saldoIndependeDaDescricaoDoMovimento() {
        String linha = "<tr><td>28/12/2026</td><td>Ajuste</td><td>2 conexões transferidas</td><td>5</td></tr>";
        assertEquals(5, FreelasApiUtils.extractConnectionStock(HISTORICO.formatted(linha)).getTotal());
    }

    @Test
    void saldoIlegivelNaoRecorreAoHistoricoAntigo() {
        String linha = "<tr><td>28/12/2026</td><td>Projeto</td><td>2 conexões usadas</td><td>—</td></tr>";
        assertNull(FreelasApiUtils.extractConnectionStock(HISTORICO.formatted(linha)).getTotal());
    }

    @Test
    void movimentoSemSaldoNaoViraTotal() {
        assertNull(FreelasApiUtils.extractConnectionStock("<p>10 conexões adicionadas</p>").getTotal());
    }

    @Test
    void semTotalSomaRenovaveisComNaoExpiraveis() {
        assertEquals(858, FreelasApiUtils.extractConnectionStock(
            "<p>300 conexoes renovaveis</p><p>558 conexoes nao expiram</p>").getTotal());
        assertEquals(300, FreelasApiUtils.extractConnectionStock("<p>300 conexoes renovaveis</p>").getTotal());
    }

    @Test
    void paginaVaziaNaoTemSaldo() {
        assertNull(FreelasApiUtils.extractConnectionStock(" ").getTotal());
        assertNull(FreelasApiUtils.extractConnectionStock(null).getTotal());
    }
}
