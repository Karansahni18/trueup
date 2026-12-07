package com.karan.trueup.banking;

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
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class BankStatementDuplicateIntegrationTest {

    private static final String LINUX = "date,description,amount,reference\n"
            + "2023-12-01,AWS EMEA SARL,-12.30,\n"
            + "2023-12-02,GOOGLE WORKSPACE,-6.00,\n";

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
                "Duplicates IT " + unique, "dup-" + unique + "@dup.test", "Str0ngPass!"));
        return jwtService.generateToken(registered.userId(), registered.tenantId(), Role.OWNER);
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] withMarker(String text) {
        byte[] body = utf8(text);
        byte[] result = new byte[body.length + 3];
        result[0] = (byte) 0xEF;
        result[1] = (byte) 0xBB;
        result[2] = (byte) 0xBF;
        System.arraycopy(body, 0, result, 3, body.length);
        return result;
    }

    private int upload(String token, byte[] body) throws Exception {
        HttpRequest request = HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + "/api/bank-imports?filename=statement.csv"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "text/csv")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void theSameStatement_withAndWithoutTheUtf8Marker_isImportedOnlyOnce() throws Exception {
        String token = newBusinessToken();

        assertThat(upload(token, withMarker(LINUX))).isEqualTo(201);   // like the curl upload
        assertThat(upload(token, utf8(LINUX))).isEqualTo(409);         // like the browser upload
    }

    @Test
    void theSameStatement_withWindowsAndLinuxLineEndings_isImportedOnlyOnce() throws Exception {
        String token = newBusinessToken();

        assertThat(upload(token, utf8(LINUX.replace("\n", "\r\n")))).isEqualTo(201);
        assertThat(upload(token, utf8(LINUX))).isEqualTo(409);
    }

    @Test
    void aStatementWithDifferentContent_isStillImported() throws Exception {
        String token = newBusinessToken();

        assertThat(upload(token, utf8(LINUX))).isEqualTo(201);
        assertThat(upload(token, utf8(LINUX.replace("-6.00", "-6.50")))).isEqualTo(201);
    }
}