package com.karan.trueup.ai;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAiCompatibleProviderTest {

    private HttpServer server;
    private final AtomicReference<String> requestPath = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> requestBody = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void respondWith(int status, String body) {
        server.createContext("/", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
    }

    private OpenAiCompatibleProvider provider(String reasoningEffort, Duration timeout) {
        return new OpenAiCompatibleProvider("http://127.0.0.1:" + server.getAddress().getPort() + "/",
                "test-key", "test-model", reasoningEffort, timeout, JsonMapper.builder().build());
    }

    @Test
    void sendsTheQuestion_andReturnsTheAnswer() {
        respondWith(200, "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"hello\"}}]}");

        String answer = provider("", Duration.ofSeconds(5)).complete("You are helpful", "Say hello");

        assertThat(answer).isEqualTo("hello");
        assertThat(requestPath.get()).isEqualTo("/chat/completions");
        assertThat(authorization.get()).isEqualTo("Bearer test-key");
        assertThat(requestBody.get()).contains("\"model\":\"test-model\"")
                .contains("You are helpful").contains("Say hello")
                .doesNotContain("reasoning_effort");
    }

    @Test
    void reasoningEffortIsSentOnlyWhenConfigured() {
        respondWith(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");

        provider("low", Duration.ofSeconds(5)).complete("s", "u");

        assertThat(requestBody.get()).contains("\"reasoning_effort\":\"low\"");
    }

    @Test
    void aFailureStatus_isReportedWithoutTheResponseBody() {
        respondWith(429, "{\"error\":\"secret details\"}");

        assertThatThrownBy(() -> provider("", Duration.ofSeconds(5)).complete("s", "u"))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("429")
                .hasMessageNotContaining("secret");
    }

    @Test
    void anAnswerWithoutChoices_isAnError() {
        respondWith(200, "{\"choices\":[]}");

        assertThatThrownBy(() -> provider("", Duration.ofSeconds(5)).complete("s", "u"))
                .isInstanceOf(AiException.class);
    }

    @Test
    void aBlankAnswer_isAnError() {
        respondWith(200, "{\"choices\":[{\"message\":{\"content\":\"   \"}}]}");

        assertThatThrownBy(() -> provider("", Duration.ofSeconds(5)).complete("s", "u"))
                .isInstanceOf(AiException.class);
    }

    @Test
    void aResponseThatIsNotJson_isAnError() {
        respondWith(200, "this is not json");

        assertThatThrownBy(() -> provider("", Duration.ofSeconds(5)).complete("s", "u"))
                .isInstanceOf(AiException.class);
    }

    @Test
    void aSlowServer_isGivenUpOn() {
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });

        assertThatThrownBy(() -> provider("", Duration.ofSeconds(1)).complete("s", "u"))
                .isInstanceOf(AiException.class);
    }

    @Test
    void aBusyAnswer_isTriedAgain_andTheLaterAnswerIsUsed() {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            boolean busy = calls.incrementAndGet() == 1;
            byte[] bytes = (busy ? "{}" : "{\"choices\":[{\"message\":{\"content\":\"second time lucky\"}}]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(busy ? 503 : 200, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });

        String answer = provider(null, Duration.ofSeconds(5)).complete("system", "user");

        org.assertj.core.api.Assertions.assertThat(answer).isEqualTo("second time lucky");
        org.assertj.core.api.Assertions.assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void aRefusalThatIsNotAboutBeingBusy_isNotTriedAgain() {
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            calls.incrementAndGet();
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> provider(null, Duration.ofSeconds(5)).complete("system", "user"))
                .isInstanceOf(AiException.class).hasMessageContaining("401");
        org.assertj.core.api.Assertions.assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void whenTheMainModelStaysBusy_theStandInModelIsAskedOnce() {
        java.util.List<String> modelsAsked = new java.util.concurrent.CopyOnWriteArrayList<>();
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean standIn = body.contains("\"model\":\"stand-in\"");
            modelsAsked.add(standIn ? "stand-in" : "main");
            byte[] bytes = (standIn ? "{\"choices\":[{\"message\":{\"content\":\"from the stand-in\"}}]}" : "{}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(standIn ? 200 : 503, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/", "test-key", "test-model", "stand-in",
                "low", Duration.ofSeconds(5), JsonMapper.builder().build());

        org.assertj.core.api.Assertions.assertThat(provider.complete("system", "user")).isEqualTo("from the stand-in");
        org.assertj.core.api.Assertions.assertThat(modelsAsked).containsExactly("main", "main", "main", "stand-in");
    }
}
