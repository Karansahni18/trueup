package com.karan.trueup.ledger;

import com.karan.trueup.TestcontainersConfiguration;
import com.karan.trueup.auth.AuthService;
import com.karan.trueup.auth.JwtService;
import com.karan.trueup.auth.dto.RegisterRequest;
import com.karan.trueup.auth.dto.RegisterResponse;
import com.karan.trueup.tenant.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class AccountApiIntegrationTest {

    private static final String ACCOUNTS = "/api/accounts";

    @Value("${local.server.port}")
    int port;

    @Autowired
    AuthService authService;

    @Autowired
    JwtService jwtService;

    private final HttpClient client = HttpClient.newHttpClient();

    private String newBusinessToken() {
        String unique = UUID.randomUUID().toString();
        RegisterResponse registered = authService.register(new RegisterRequest(
                "Accounts IT " + unique, "accounts-" + unique + "@accounts.test", "Str0ngPass!"));
        return jwtService.generateToken(registered.userId(), registered.tenantId(), Role.OWNER);
    }

    private HttpResponse<String> send(String method, String token, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + ACCOUNTS));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (json != null) {
            builder.header("Content-Type", "application/json");
        }
        builder.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String account(String code, String name, String type) {
        return "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"type\":\"" + type + "\"}";
    }

    @Test
    void theListShowsTheDefaultAccounts_sortedByCode() throws Exception {
        String token = newBusinessToken();

        HttpResponse<String> response = send("GET", token, null);

        assertThat(response.statusCode()).isEqualTo(200);
        String body = response.body();
        assertThat(body).contains("\"code\":\"1000\"").contains("\"code\":\"1100\"").contains("\"code\":\"3000\"")
                .contains("\"code\":\"4000\"").contains("\"code\":\"5000\"").contains("\"code\":\"5100\"")
                .contains("\"currency\":\"USD\"");
        assertThat(body.indexOf("\"code\":\"1000\"")).isLessThan(body.indexOf("\"code\":\"5100\""));
    }

    @Test
    void aNewExpenseAccount_isCreated_andAppearsInTheList() throws Exception {
        String token = newBusinessToken();

        HttpResponse<String> created = send("POST", token, account("5200", "Operating Expenses", "EXPENSE"));

        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.body()).contains("\"code\":\"5200\"").contains("\"type\":\"EXPENSE\"")
                .contains("\"currency\":\"USD\"");
        assertThat(send("GET", token, null).body()).contains("Operating Expenses");
    }

    @Test
    void aCodeThatAlreadyExists_isRefused() throws Exception {
        String token = newBusinessToken();

        HttpResponse<String> response = send("POST", token, account("5000", "Another fees account", "EXPENSE"));

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).contains("already exists");
    }

    @Test
    void anAssetAccountCannotBeCreated() throws Exception {
        String token = newBusinessToken();

        HttpResponse<String> response = send("POST", token, account("1500", "Petty cash", "ASSET"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("EXPENSE or REVENUE");
    }

    @Test
    void aBadCode_isRefusedWithAFieldMessage() throws Exception {
        String token = newBusinessToken();

        HttpResponse<String> response = send("POST", token, account("12ab", "Bad code", "EXPENSE"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("must be 4 to 6 digits");
    }

    @Test
    void anotherBusinessDoesNotSeeMyNewAccount() throws Exception {
        String mine = newBusinessToken();
        String theirs = newBusinessToken();
        assertThat(send("POST", mine, account("5200", "Operating Expenses", "EXPENSE")).statusCode()).isEqualTo(201);

        assertThat(send("GET", theirs, null).body()).doesNotContain("\"code\":\"5200\"");
    }

    @Test
    void brokenJson_getsAClean400_notAConfusing401() throws Exception {
        String token = newBusinessToken();

        HttpResponse<String> response = send("POST", token, "{not json");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("not valid JSON");
    }

    @Test
    void withoutALogin_theDoorsAreClosed() throws Exception {
        assertThat(send("GET", null, null).statusCode()).isEqualTo(401);
        assertThat(send("POST", null, account("5200", "Operating Expenses", "EXPENSE")).statusCode()).isEqualTo(401);
    }
}