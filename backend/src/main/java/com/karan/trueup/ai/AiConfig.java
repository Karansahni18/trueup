package com.karan.trueup.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

@Configuration
public class AiConfig {

    @Bean
    AiProvider aiProvider(@Value("${trueup.ai.enabled:false}") boolean enabled,
                          @Value("${trueup.ai.api-key:}") String apiKey,
                          @Value("${trueup.ai.base-url:}") String baseUrl,
                          @Value("${trueup.ai.model:}") String model,
                          @Value("${trueup.ai.fallback-model:}") String fallbackModel,
                          @Value("${trueup.ai.reasoning-effort:}") String reasoningEffort,
                          @Value("${trueup.ai.timeout-seconds:20}") int timeoutSeconds,
                          JsonMapper jsonMapper) {
        if (!enabled || apiKey.isBlank() || baseUrl.isBlank() || model.isBlank()) {
            return new DisabledAiProvider();
        }
        return new OpenAiCompatibleProvider(baseUrl, apiKey, model, fallbackModel, reasoningEffort,
                Duration.ofSeconds(timeoutSeconds), jsonMapper);
    }
}