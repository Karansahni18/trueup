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

    /** Statuses that mean "not now", and how long to wait before each further try. */
    private static final java.util.Set<Integer> BUSY_STATUSES = java.util.Set.of(429, 500, 502, 503, 504);
    private static final long[] RETRY_PAUSES_MS = {600, 1800};

    private final String chatUrl;
    private final String apiKey;
    private final String model;
    /** Asked once when the main model is still busy after the retries. Empty means there is none. */
    private final String fallbackModel;
    private final String reasoningEffort;
    private final Duration timeout;
    private final JsonMapper jsonMapper;
    private final HttpClient client;

    public OpenAiCompatibleProvider(String baseUrl, String apiKey, String model, String reasoningEffort,
                                    Duration timeout, JsonMapper jsonMapper) {
        this(baseUrl, apiKey, model, "", reasoningEffort, timeout, jsonMapper);
    }

    public OpenAiCompatibleProvider(String baseUrl, String apiKey, String model, String fallbackModel,
                                    String reasoningEffort, Duration timeout, JsonMapper jsonMapper) {
        this.fallbackModel = fallbackModel == null ? "" : fallbackModel.trim();
        this.chatUrl = baseUrl.endsWith("/") ? baseUrl + "chat/completions" : baseUrl + "/chat/completions";
        this.apiKey = apiKey;
        this.model = model;
        this.reasoningEffort = reasoningEffort;
        this.timeout = timeout;
        this.jsonMapper = jsonMapper;
        this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    /**
     * Asks the main model, trying again after a short pause while it says it is busy.
     * Returns null if it did not answer in time, so the caller can turn to the stand-in.
     */
    private HttpResponse<String> askPatiently(String effort, String systemPrompt, String userPrompt)
            throws IOException, InterruptedException {
        try {
            HttpResponse<String> response = ask(model, effort, systemPrompt, userPrompt);
            for (long pause : RETRY_PAUSES_MS) {
                if (!BUSY_STATUSES.contains(response.statusCode())) {
                    break;
                }
                Thread.sleep(pause);
                response = ask(model, effort, systemPrompt, userPrompt);
            }
            return response;
        } catch (java.net.http.HttpTimeoutException ex) {
            return null;
        }
    }

    private HttpResponse<String> ask(String modelName, String effort, String systemPrompt, String userPrompt)
            throws IOException, InterruptedException {
        String body = jsonMapper.writeValueAsString(new ChatRequest(modelName,
                List.of(new ChatMessage("system", systemPrompt), new ChatMessage("user", userPrompt)), effort));
        HttpRequest request = HttpRequest.newBuilder(URI.create(chatUrl))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        try {
            String effort = (reasoningEffort == null || reasoningEffort.isBlank()) ? null : reasoningEffort;
            HttpResponse<String> response = askPatiently(effort, systemPrompt, userPrompt);
            // Still busy, or no answer in time: a popular model can be overloaded for minutes.
            // Ask the stand-in once.
            if ((response == null || BUSY_STATUSES.contains(response.statusCode())) && !fallbackModel.isEmpty()) {
                response = ask(fallbackModel, null, systemPrompt, userPrompt);
            }
            if (response == null) {
                throw new AiException("The AI service did not answer in time");
            }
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