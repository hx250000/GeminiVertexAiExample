package org.example.vertexaiexample.config;

import com.google.genai.Client;
import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.ExceptionLog;
import org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiConnectionProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.Assert;

@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.ai.google.genai.vertex-ai", havingValue = "true")
class VertexAiConfig {

    @Bean
    Client googleGenAiClient(GoogleGenAiConnectionProperties properties) {
        String apiKey = properties.getApiKey();
        Assert.hasText(apiKey, ExceptionLog.validation(log, "GEMINI_API_KEY is required for Vertex AI Express Mode"));
        // Spring AI 2.0.0 ignores the API key in its default Vertex AI client.
        return Client.builder().vertexAI(true).apiKey(apiKey).build();
    }
}
