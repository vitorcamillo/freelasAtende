package com.freelasatende.service.impl;

import com.freelasatende.model.entity.Projeto;
import com.freelasatende.model.enums.TipoServico;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClassificadorTipoServicoTest {

    @ParameterizedTest
    @CsvSource({
        "Site profissional e lading page,,,SITE",
        "Sistema de gestao para clinicas de estetica,,,SISTEMA",
        "Aplicativo de cadastro de psicologos,,,APLICATIVO",
        "Automacao para preenchimento de formulario,,,AUTOMACAO",
        "Instalacao e configuracao de sistema em VPS,,,AJUSTE",
        "Web app educativo de jogos,,,SISTEMA",
        "APP WEB,,,SISTEMA",
        "'','','',",
        "botao,,,",
        "Botão rápido,,,",
        "Lading page,,corrigir erro,SITE",
        "Projeto,Automação,aplicativo,",
        ",,Correção de app,",
        "Desenvolvimento de sistema com integração API,,,",
        "React Native com API,,,",
        "Integração de web app,,,",
        "Site com CRM,,,",
        "Ajustes em site e aplicativo,,,AJUSTE",
        "Corrigir erro na integração do site,,,AJUSTE",
        "Automatização de contatos recebidos pelo site,,,",
        "Desenvolvimento de sites,,,SITE",
        "Migrar prototipo de app de manutenção,,,APLICATIVO",
        "Alteração e manutenção de portal,,,AJUSTE",
        "Criar aplicativo para rastrear bugs,,,",
        "Corrigir bug em aplicativo,,,AJUSTE",
        "Code review de segurança de um CRM,,,AJUSTE",
        "Desenvolvimento de slot 5/3,Desenvolvimento de Games,site com erro,",
        "Nova landing page para aplicativo de representantes comerciais | Projeto,,,SITE",
        "Página moderna do nosso app,,,SITE",
        "Landing page para aplicativo mobile,,,SITE",
        "Landing page para app Android ou iOS,,,SITE",
        "Site do app Android e iOS,,,SITE",
        "Site para aplicativo Android/iOS,,,SITE",
        "'Site para app Android, iOS',,,SITE",
        "Site para aplicativo e automação,,,",
        "Site e aplicativo para clínica,,,",
        "Site com aplicativo,,,",
        "Site de vendas e app de entregas,,,",
        "Transformar site para aplicativo,,,",
        "Aplicativo para site de vendas,,,"
    })
    void classificaPorPalavraEPrioridade(String titulo, String subcategoria, String descricao,
                                         TipoServico esperado) {
        Projeto projeto = Projeto.builder()
            .titulo(titulo)
            .subcategoria(subcategoria)
            .descricao(descricao)
            .build();

        assertEquals(Optional.ofNullable(esperado), ClassificadorTipoServico.classificar(projeto));
    }

    @ParameterizedTest
    @CsvSource({
        "React Native com API,APLICATIVO",
        "Site com CRM,SISTEMA",
        "Ajustes em site e aplicativo,AJUSTE",
        "Automatização de contatos recebidos pelo site,AUTOMACAO",
        "Botão rápido,SITE",
        "'',SITE",
        "Criar aplicativo para rastrear bugs,APLICATIVO",
        "Corrigir bug em aplicativo,AJUSTE",
        "Landing page para aplicativo mobile,SITE",
        "Site e aplicativo mobile,APLICATIVO",
        ",SITE"
    })
    void referencia(String titulo, TipoServico esperado) {
        Projeto projeto = titulo == null ? null : Projeto.builder().titulo(titulo).build();
        assertEquals(esperado, ClassificadorTipoServico.referencia(projeto, false));
    }

    @ParameterizedTest
    @CsvSource({
        "SITE DE RIFA COM PAINEL URGENTE,,SISTEMA,SITE",
        "Sistema com API,,SISTEMA,AUTOMACAO",
        "Aplicativo com API,,APLICATIVO,APLICATIVO",
        "Visualizador web 3D,Importação de modelos.<br/>Troca em tempo real.<br/>Painel simples,SISTEMA,SITE",
        "Site institucional,Login painel dashboard chat,SITE,SITE",
        "Corrigir site,Login painel chat mapas estoque,AJUSTE,AJUSTE",
        "Automação,Login painel chat mapas,SISTEMA,AUTOMACAO",
        "Aplicativo,Login painel chat mapas,APLICATIVO,APLICATIVO"
    })
    void referenciaPorEscopo(String titulo, String descricao, TipoServico semMedia, TipoServico comMedia) {
        Projeto projeto = Projeto.builder().titulo(titulo).descricao(descricao).build();
        assertEquals(semMedia, ClassificadorTipoServico.referencia(projeto, false));
        assertEquals(comMedia, ClassificadorTipoServico.referencia(projeto, true));
    }
}
