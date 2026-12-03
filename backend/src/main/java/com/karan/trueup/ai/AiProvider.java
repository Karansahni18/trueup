package com.karan.trueup.ai;

public interface AiProvider {

    boolean isAvailable();

    /** Sends one question and returns the model's text answer. Throws AiException if anything goes wrong. */
    String complete(String systemPrompt, String userPrompt);
}