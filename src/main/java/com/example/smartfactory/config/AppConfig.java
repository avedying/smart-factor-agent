package com.example.smartfactory.config;

import com.example.smartfactory.llm.ArkProperties;
import com.example.smartfactory.llm.ArkResponsesLlmClient;
import com.example.smartfactory.llm.LlmClient;
import com.example.smartfactory.llm.MockLlmClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
@EnableConfigurationProperties({AgentProperties.class, ArkProperties.class})
public class AppConfig {

    @Bean
    @Primary
    public LlmClient routedLlmClient(
            AgentProperties agentProperties,
            ArkProperties arkProperties,
            ObjectMapper objectMapper
    ) {
        String provider = agentProperties.getLlm().getProvider();
        if (provider == null) provider = "mock";
        String p = provider.trim().toLowerCase();

        return switch (p) {
            case "ark" -> new ArkResponsesLlmClient(arkProperties, objectMapper); // 手动 new，不让 Spring 预先扫描
            case "mock" -> new MockLlmClient(); // 手动 new
            default -> throw new IllegalArgumentException("Unsupported agent.llm.provider: " + provider + " (use mock|ark)");
        };
    }
}