package com.karan.trueup.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/** Talks to any service that offers the common "chat completions" format. */
public class OpenAiCompatibleProvider implements AiProvider {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChatRequest(String model, List<ChatMessage> messages,
                              @JsonProperty("reasoning_effort") String reasoningEffort) {
    }

    public record ChatMessage(String role, String content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChatResponse(List<Choice> choices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Choice(ResponseMessage message) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ResponseMessage(String content) {
    }

    private final String chatUrl;
    private final String apiKey;
    private final String model;
    private final String reasoningEffort;
    private final Duration timeout;
    private final JsonMapper jsonMapper;
    private final HttpClient client;

    public OpenAiCompatibleProvider(String baseUrl, String apiKey, String model, String reasoningEffort,
                                    Duration timeout, JsonMapper jsonMapper) {
        this.chatUrl = baseUrl.endsWith("/") ? baseUrl + "chat/completions" : baseUrl + "/chat/completions";
        this.apiKey = apiKey;
        this.model = model;
        this.reasoningEffort = reasoningEffort;
        this.timeout = timeout;
        this.jsonMapper = jsonMapper;
        this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        try {
            String effort = (reasoningEffort == null || reasoningEffort.isBlank()) ? null : reasoningEffort;
            String body = jsonMapper.writeValueAsString(new ChatRequest(model,
                    List.of(new ChatMessage("system", systemPrompt), new ChatMessage("user", userPrompt)), effort));

            HttpRequest request = HttpRequest.newBuilder(URI.create(chatUrl))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                // Only the status: the body could echo what we sent.
                throw new AiException("The AI service answered with status " + response.statusCode());
            }

            ChatResponse parsed = jsonMapper.readValue(response.body(), ChatResponse.class);
            if (parsed.choices() == null || parsed.choices().isEmpty() || parsed.choices().get(0).message() == null) {
                throw new AiException("The AI service sent no answer");
            }
            String content = parsed.choices().get(0).message().content();
            if (content == null || content.isBlank()) {
                throw new AiException("The AI service sent an empty answer");
            }
            return content;
        } catch (AiException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiException("The AI call was interrupted", ex);
        } catch (IOException | RuntimeException ex) {
            throw new AiException("The AI service could not be reached or understood", ex);
        }
    }
}