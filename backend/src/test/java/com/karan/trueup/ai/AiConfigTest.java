package com.karan.trueup.ai;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AiConfigTest {

    private final AiConfig config = new AiConfig();
    private final JsonMapper mapper = JsonMapper.builder().build();

    private AiProvider build(boolean enabled, String apiKey) {
        return config.aiProvider(enabled, apiKey, "https://example.test/v1/", "some-model", "", "low", 20, mapper);
    }

    @Test
    void switchedOff_givesTheDisabledProvider() {
        AiProvider provider = build(false, "a-key");

        assertThat(provider).isInstanceOf(DisabledAiProvider.class);
        assertThat(provider.isAvailable()).isFalse();
    }

    @Test
    void switchedOnWithoutAKey_stillGivesTheDisabledProvider() {
        assertThat(build(true, "  ")).isInstanceOf(DisabledAiProvider.class);
    }

    @Test
    void switchedOnWithAKey_givesTheRealProvider() {
        AiProvider provider = build(true, "a-key");

        assertThat(provider).isInstanceOf(OpenAiCompatibleProvider.class);
        assertThat(provider.isAvailable()).isTrue();
    }
}