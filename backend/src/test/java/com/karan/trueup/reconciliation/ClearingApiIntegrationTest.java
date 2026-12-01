package com.karan.trueup.reconciliation;

import com.karan.trueup.TestcontainersConfiguration;
import com.karan.trueup.auth.AuthService;
import com.karan.trueup.auth.JwtService;
import com.karan.trueup.auth.dto.RegisterRequest;
import com.karan.trueup.auth.dto.RegisterResponse;
import com.karan.trueup.ledger.Account;
import com.karan.trueup.ledger.AccountRepository;
import com.karan.trueup.ledger.Direction;
import com.karan.trueup.ledger.LedgerService;
import com.karan.trueup.ledger.PostEntryCommand;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ClearingApiIntegrationTest {

    private static final String CLEARING = "/api/reconciliation/clearing";

    private record Business(UUID tenantId, String token) {
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    AuthService authService;

    @Autowired
    JwtService jwtService;

    @Autowired
    AccountRepository accountRepository;

    @Autowired
    LedgerService ledgerService;

    private final HttpClient client = HttpClient.newHttpClient();

    private Business newBusiness() {
        String unique = UUID.randomUUID().toString();
        RegisterResponse registered = authService.register(new RegisterRequest(
                "Clearing IT " + unique, "clearing-" + unique + "@clearing.test", "Str0ngPass!"));
        return new Business(registered.tenantId(),
                jwtService.generateToken(registered.userId(), registered.tenantId(), Role.OWNER));
    }

    private void post(UUID tenantId, LocalDate date, String description, String debitCode, String creditCode, long amount) {
        Account debit = accountRepository.findByTenantIdAndCode(tenantId, debitCode).orElseThrow();
        Account credit = accountRepository.findByTenantIdAndCode(tenantId, creditCode).orElseThrow();
        ledgerService.postEntry(new PostEntryCommand(tenantId, date, description,
                List.of(new PostEntryCommand.Line(debit.getId(), Direction.DEBIT, amount),
                        new PostEntryCommand.Line(credit.getId(), Direction.CREDIT, amount))));
    }

    /** A 100.00 sale, then a payout of 96.80. Clearing keeps the 3.20 difference. */
    private void chargeAndPayout(UUID tenantId) {
        post(tenantId, LocalDate.of(2023, 11, 14), "Stripe charge ch_it", "1100", "4000", 10000);
        post(tenantId, LocalDate.of(2023, 11, 15), "Stripe payout po_it", "1000", "1100", 9680);
    }

    private HttpResponse<String> get(String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + CLEARING)).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> recordFees(String token, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + CLEARING + "/fees"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void clearingShowsTheUnexplainedDifference() throws Exception {
        Business a = newBusiness();
        chargeAndPayout(a.tenantId());

        HttpResponse<String> response = get(a.token());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"debitsMinor\":10000")
                .contains("\"creditsMinor\":9680")
                .contains("\"balanceMinor\":320")
                .contains("Clearing still holds 3.20 USD");
    }

    @Test
    void recordingTheFee_bringsClearingToZero() throws Exception {
        Business a = newBusiness();
        chargeAndPayout(a.tenantId());

        HttpResponse<String> recorded = recordFees(a.token(), "{\"amountMinor\":320,\"description\":\"Stripe fees on po_it\"}");

        assertThat(recorded.statusCode()).isEqualTo(201);
        assertThat(recorded.body()).contains("\"journalEntryId\"").contains("\"remainingClearingMinor\":0");
        assertThat(get(a.token()).body()).contains("\"balanceMinor\":0").contains("Clearing is empty");
    }

    @Test
    void feesCanBeRecordedInParts() throws Exception {
        Business a = newBusiness();
        chargeAndPayout(a.tenantId());

        assertThat(recordFees(a.token(), "{\"amountMinor\":100}").body()).contains("\"remainingClearingMinor\":220");
        assertThat(recordFees(a.token(), "{\"amountMinor\":220}").body()).contains("\"remainingClearingMinor\":0");
    }

    @Test
    void cannotRecordMoreThanClearingHolds() throws Exception {
        Business a = newBusiness();
        chargeAndPayout(a.tenantId());

        HttpResponse<String> response = recordFees(a.token(), "{\"amountMinor\":321}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("cannot be recorded as fees");
        assertThat(get(a.token()).body()).contains("\"balanceMinor\":320");
    }

    @Test
    void anotherBusinessHasItsOwnEmptyClearing() throws Exception {
        Business a = newBusiness();
        Business b = newBusiness();
        chargeAndPayout(a.tenantId());

        assertThat(get(b.token()).body()).contains("\"balanceMinor\":0").contains("Clearing is empty");
        assertThat(recordFees(b.token(), "{\"amountMinor\":1}").statusCode()).isEqualTo(400);
    }

    @Test
    void withoutALogin_bothDoorsAreClosed() throws Exception {
        assertThat(get(null).statusCode()).isEqualTo(401);
        assertThat(recordFees(null, "{\"amountMinor\":100}").statusCode()).isEqualTo(401);
    }
}