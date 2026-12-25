package com.freelasatende.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VariavelVaziaNoComposeTest {
    private final MockEnvironment env = new MockEnvironment();

    VariavelVaziaNoComposeTest() throws IOException {
        new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yml"))
                .forEach(env.getPropertySources()::addLast);
    }

    @Test
    void aceitaIdVazioNasDuasPlataformas() {
        env.setProperty("FREELANCER_BIDDER_ID", "");
        Binder binder = Binder.get(env);
        assertEquals(0L, binder.bindOrCreate("freelancer", FreelancerConfig.class).getBidderId());
        assertEquals(0L, binder.bindOrCreate("freelancer-br", FreelancerBrConfig.class).getBidderId());
    }

    private IaConfig ia() {
        return Binder.get(env).bindOrCreate("ia", IaConfig.class);
    }

    @Test
    void escolhePrimeiraChavePreenchida() {
        env.withProperty("IA_API_KEY", "a").withProperty("OPENAI_API_KEY", "b")
                .withProperty("ANTHROPIC_AUTH_TOKEN", "").withProperty("IA_BASE_URL", "");
        assertEquals("a", ia().getApiKey());
        assertEquals("https://api.openai.com/v1", ia().getBaseUrl());
        env.setProperty("ANTHROPIC_AUTH_TOKEN", "c");
        assertEquals("a", ia().getApiKey());
        env.setProperty("IA_BASE_URL", "https://api.anthropic.com/v1");
        assertEquals("c", ia().getApiKey());
        env.setProperty("IA_BASE_URL", "");
        env.setProperty("ANTHROPIC_AUTH_TOKEN", " ");
        env.setProperty("IA_API_KEY", " ");
        assertEquals("b", ia().getApiKey());
        env.setProperty("OPENAI_API_KEY", "");
        assertEquals("", ia().getApiKey());
    }

    @Test
    void restringeChavesAoDestino() {
        env.withProperty("OPENAI_API_KEY", "b").withProperty("ANTHROPIC_AUTH_TOKEN", "c");
        for (String url : new String[]{"https://externo.test", "https://api.openai.com.externo.test",
                "http://api.openai.com", "https://api.openai.com:8443", "https://api.anthropic.com@externo.test"}) {
            env.setProperty("IA_BASE_URL", url);
            assertEquals("", ia().getApiKey());
        }
        env.setProperty("IA_BASE_URL", "https://api.openai.com/v1");
        assertEquals("b", ia().getApiKey());
        env.setProperty("IA_BASE_URL", "https://api.anthropic.com/v1");
        env.setProperty("ANTHROPIC_AUTH_TOKEN", "");
        assertEquals("", ia().getApiKey());
    }

    @Test
    void respeitaPropriedadesDiretas() {
        env.withProperty("ia.api-key", "").withProperty("IA_API_KEY", "a")
                .withProperty("ia.base-url", "http://localhost");
        assertEquals("", ia().getApiKey());
        assertEquals("http://localhost", ia().getBaseUrl());
    }
}
