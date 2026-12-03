package com.karan.trueup.ai;

public class DisabledAiProvider implements AiProvider {

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        throw new AiException("AI is switched off");
    }
}