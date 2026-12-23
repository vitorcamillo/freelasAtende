package com.freelasatende.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.freelasatende.config.FreelancerConfig;
import com.freelasatende.model.dto.MensagemConversa;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FreelancerCurrentInboxMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void mapeiaThreadsDaApiDeMensagens() throws Exception {
        var root = objectMapper.readTree("""
            {"result":{"threads":[{"id":81,"context":{"id":40670568,"type":"project"},
              "message":{"id":91,"message":"Hello Vitor","time_created":1787679000,"from_user":123},
              "is_read":false}],"users":{"123":{"username":"client-one"}}}}
            """);

        var conversas = FreelancerInboxMapper.listarConversas(root, new FreelancerConfig());

        assertEquals(1, conversas.size());
        assertEquals(81L, conversas.get(0).getIdConversa());
        assertEquals(40670568L, conversas.get(0).getIdProjeto());
        assertEquals("Hello Vitor", conversas.get(0).getUltimaMensagem());
        assertFalse(conversas.get(0).getVisualizada());
        assertFalse(conversas.get(0).getReadOnly());
    }

    @Test
    void mapeiaMensagensDaApiAtual() throws Exception {
        var root = objectMapper.readTree("""
            {"result":{"messages":[{"id":91,"thread_id":81,"message":"Hello Vitor",
              "time_created":1787679000,"from_user":123}],"users":{"123":{"username":"client-one"}}}}
            """);

        var mensagens = FreelancerInboxMapper.listarMensagens(root, 81L, 0L);

        assertEquals(1, mensagens.size());
        assertEquals("Hello Vitor", mensagens.get(0).getTexto());
        assertEquals("client-one", mensagens.get(0).getNomePessoa());
        assertEquals(1787679000000L, mensagens.get(0).getDataCriacaoMillis());
        assertEquals(91L, mensagens.get(0).getId());
    }

    @Test
    void mensagemSemIdRecebeOMesmoIdEmTodaLeitura() throws Exception {
        var root = objectMapper.readTree("""
            {"result":{"messages":[
              {"message":"Ok","time_created":1787679000,"from_user":123},
              {"message":"Ok","time_created":1787679060,"from_user":123},
              {"message":"Ok","time_created":1787679000,"from_user":456},
              {"message":"Pode ser","time_created":1787679000,"from_user":123}]}}
            """);

        var primeira = ids(root, 81L);

        assertEquals(primeira, ids(root, 81L));
        assertEquals(4, Set.copyOf(primeira).size());
        assertTrue(primeira.stream().allMatch(id -> id > 0));
        assertTrue(Collections.disjoint(primeira, ids(root, 82L)));
    }

    @Test
    void separaMinhasMensagensDasDoCliente() throws Exception {
        var root = objectMapper.readTree("""
            {"result":{"messages":[
              {"id":1,"message":"Oi","time_created":1787679000,"from_user":123},
              {"id":2,"message":"Ola","time_created":1787679060,"from_user":777},
              {"id":3,"message":"Sem autor","time_created":1787679070}]}}
            """);

        assertEquals(List.of(false, true, false), autoria(root, 777L));
        assertEquals(List.of(false, false, false), autoria(root, 0L));
    }

    private List<Boolean> autoria(JsonNode root, long minhaContaId) {
        return FreelancerInboxMapper.listarMensagens(root, 81L, minhaContaId).stream()
            .map(MensagemConversa::getEnviadaPorMim).toList();
    }

    private List<Long> ids(JsonNode root, long threadId) {
        return FreelancerInboxMapper.listarMensagens(root, threadId, 0L).stream()
            .map(MensagemConversa::getId).toList();
    }
}
