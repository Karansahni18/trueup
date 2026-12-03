package com.karan.trueup.reconciliation;

import com.karan.trueup.TestcontainersConfiguration;
import com.karan.trueup.ai.AiProvider;
import com.karan.trueup.auth.AuthService;
import com.karan.trueup.auth.JwtService;
import com.karan.trueup.auth.dto.RegisterRequest;
import com.karan.trueup.auth.dto.RegisterResponse;
import com.karan.trueup.tenant.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, AccountSuggestionApiIntegrationTest.FakeAi.class})
class AccountSuggestionApiIntegrationTest {

    static final AtomicReference<String> LAST_PROMPT = new AtomicReference<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeAi {

        @Bean
        @Primary
        AiProvider fakeAiProvider() {
            return new AiProvider() {
                @Override
                public boolean isAvailable() {
                    return true;
                }

                @Override
                public String complete(String systemPrompt, String userPrompt) {
                    LAST_PROMPT.set(userPrompt);
                    return "{\"accountCode\":\"5000\",\"confidence\":\"HIGH\",\"reason\":\"Bank fees are small recurring charges.\"}";
                }
            };
        }
    }

    private static final String CSV = String.join("\n",
            "date,description,amount,reference",
            "2023-11-16,\"OFFICE SUPPLIES, INC\",-45.20,",
            "2023-11-17,BANK FEE,-3.00,") + "\n";

    private record Business(UUID tenantId, String email, String token) {
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    AuthService authService;

    @Autowired
    JwtService jwtService;

    private final HttpClient client = HttpClient.newHttpClient();

    private Business newBusiness() {
        String unique = UUID.randomUUID().toString();
        String email = "suggest-" + unique + "@suggest.test";
        RegisterResponse registered = authService.register(
                new RegisterRequest("Suggest IT " + unique, email, "Str0ngPass!"));
        return new Business(registered.tenantId(), email,
                jwtService.generateToken(registered.userId(), registered.tenantId(), Role.OWNER));
    }

    private HttpResponse<String> send(String method, String path, String token, String contentType, String body)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String bankFeeIdAfterUpload(Business business) throws Exception {
        assertThat(send("POST", "/api/bank-imports?filename=s.csv", business.token(), "text/csv", CSV).statusCode())
                .isEqualTo(201);
        String body = send("GET", "/api/reconciliation/exceptions", business.token(), null, null).body();
        Matcher found = Pattern.compile("\"id\":\"([0-9a-f-]{36})\",\"date\":\"[^\"]*\",\"description\":\"BANK FEE\"")
                .matcher(body);
        assertThat(found.find()).isTrue();
        return found.group(1);
    }

    private static String suggestionPath(String bankTransactionId) {
        return "/api/reconciliation/exceptions/bank/" + bankTransactionId + "/suggestion";
    }

    @Test
    void anUnmatchedBankLineGetsASuggestion() throws Exception {
        Business a = newBusiness();
        String feeId = bankFeeIdAfterUpload(a);

        HttpResponse<String> response = send("GET", suggestionPath(feeId), a.token(), null, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"available\":true")
                .contains("\"accountCode\":\"5000\"")
                .contains("\"accountName\":\"Processing Fees\"")
                .contains("\"confidence\":\"HIGH\"");
    }

    @Test
    void whatIsSentToTheAi_neverContainsTheBusinessOrTheUser() throws Exception {
        Business a = newBusiness();
        String feeId = bankFeeIdAfterUpload(a);

        send("GET", suggestionPath(feeId), a.token(), null, null);

        String prompt = LAST_PROMPT.get();
        assertThat(prompt).contains("BANK FEE").contains("3.00 USD");
        assertThat(prompt).doesNotContain(a.tenantId().toString()).doesNotContain(a.email()).doesNotContain(feeId);
    }

    @Test
    void anotherBusinessCannotGetASuggestionForMyBankLine() throws Exception {
        Business a = newBusiness();
        Business b = newBusiness();
        String feeId = bankFeeIdAfterUpload(a);

        assertThat(send("GET", suggestionPath(feeId), b.token(), null, null).statusCode()).isEqualTo(404);
    }

    @Test
    void aBankLineThatIsAlreadyRecorded_getsNoSuggestion() throws Exception {
        Business a = newBusiness();
        String feeId = bankFeeIdAfterUpload(a);
        assertThat(send("POST", "/api/reconciliation/exceptions/bank/" + feeId + "/record", a.token(),
                "application/json", "{\"accountCode\":\"5000\"}").statusCode()).isEqualTo(201);

        assertThat(send("GET", suggestionPath(feeId), a.token(), null, null).statusCode()).isEqualTo(409);
    }

    @Test
    void withoutALogin_theDoorIsClosed() throws Exception {
        assertThat(send("GET", suggestionPath(UUID.randomUUID().toString()), null, null, null).statusCode())
                .isEqualTo(401);
    }
}