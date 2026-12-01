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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ReconciliationApiIntegrationTest {

    private static final String CSV = String.join("\n",
            "date,description,amount,reference",
            "2023-11-15,STRIPE TRANSFER,96.80,po_demo",
            "2023-11-16,\"OFFICE SUPPLIES, INC\",-45.20,",
            "2023-11-17,BANK FEE,-3.00,") + "\n";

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
                "Recon IT " + unique, "recon-" + unique + "@recon.test", "Str0ngPass!"));
        String token = jwtService.generateToken(registered.userId(), registered.tenantId(), Role.OWNER);
        return new Business(registered.tenantId(), token);
    }

    /** Puts "Stripe payout po_demo" of 96.80 into the Bank account, like the Stripe worker would. */
    private void postStripePayout(UUID tenantId) {
        Account bank = accountRepository.findByTenantIdAndCode(tenantId, "1000").orElseThrow();
        Account clearing = accountRepository.findByTenantIdAndCode(tenantId, "1100").orElseThrow();
        ledgerService.postEntry(new PostEntryCommand(tenantId, LocalDate.of(2023, 11, 15),
                "Stripe payout po_demo",
                List.of(new PostEntryCommand.Line(bank.getId(), Direction.DEBIT, 9680),
                        new PostEntryCommand.Line(clearing.getId(), Direction.CREDIT, 9680))));
    }

    private HttpResponse<String> request(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.header("Content-Type", "text/csv");
        }
        builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void uploadStatement(Business business) throws Exception {
        assertThat(request("POST", "/api/bank-imports?filename=november.csv", business.token(), CSV).statusCode())
                .isEqualTo(201);
    }

    @Test
    void runMatchesThePayout_andLeavesTheOtherBankLinesUnmatched() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);

        HttpResponse<String> run = request("POST", "/api/reconciliation/run", a.token(), null);

        assertThat(run.statusCode()).isEqualTo(200);
        assertThat(run.body())
                .contains("\"matchesCreated\":1")
                .contains("\"unmatchedBankTransactions\":2")
                .contains("\"unmatchedLedgerLines\":0");

        HttpResponse<String> matches = request("GET", "/api/reconciliation/matches", a.token(), null);
        assertThat(matches.statusCode()).isEqualTo(200);
        assertThat(matches.body())
                .contains("\"bankDescription\":\"STRIPE TRANSFER\"")
                .contains("\"ledgerDescription\":\"Stripe payout po_demo\"")
                .contains("\"rule\":\"REFERENCE\"")
                .contains("\"confidence\":100");
    }

    @Test
    void runningTwiceCreatesNothingNew() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        request("POST", "/api/reconciliation/run", a.token(), null);

        HttpResponse<String> second = request("POST", "/api/reconciliation/run", a.token(), null);

        assertThat(second.body())
                .contains("\"matchesCreated\":0")
                .contains("\"unmatchedBankTransactions\":2")
                .contains("\"unmatchedLedgerLines\":0");
        assertThat(request("GET", "/api/reconciliation/matches", a.token(), null).body())
                .containsOnlyOnce("\"rule\":\"REFERENCE\"");
    }

    @Test
    void aLedgerLineWithoutABankLine_staysUnmatched() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());

        HttpResponse<String> run = request("POST", "/api/reconciliation/run", a.token(), null);

        assertThat(run.body())
                .contains("\"matchesCreated\":0")
                .contains("\"unmatchedBankTransactions\":0")
                .contains("\"unmatchedLedgerLines\":1");
    }

    @Test
    void anotherBusinessSeesNothingOfIt() throws Exception {
        Business a = newBusiness();
        Business b = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        request("POST", "/api/reconciliation/run", a.token(), null);

        assertThat(request("GET", "/api/reconciliation/matches", b.token(), null).body()).isEqualTo("[]");
        assertThat(request("POST", "/api/reconciliation/run", b.token(), null).body())
                .contains("\"matchesCreated\":0")
                .contains("\"unmatchedBankTransactions\":0")
                .contains("\"unmatchedLedgerLines\":0");
    }

    @Test
    void withoutALogin_bothDoorsAreClosed() throws Exception {
        assertThat(request("POST", "/api/reconciliation/run", null, null).statusCode()).isEqualTo(401);
        assertThat(request("GET", "/api/reconciliation/matches", null, null).statusCode()).isEqualTo(401);
    }

    
    @Test
    void afterARun_theUnmatchedBankLinesAreListedWithAnExplanation() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        request("POST", "/api/reconciliation/run", a.token(), null);

        HttpResponse<String> response = request("GET", "/api/reconciliation/exceptions", a.token(), null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"currency\":\"USD\"")
                .contains("\"description\":\"OFFICE SUPPLIES, INC\"")
                .contains("\"description\":\"BANK FEE\"")
                .contains("\"reason\":\"NO_CANDIDATE\"")
                .contains("has not been recorded yet")
                .contains("\"ledgerLines\":[]")
                .doesNotContain("STRIPE TRANSFER");
    }

    @Test
    void linesThatWouldMatchOnTheNextRun_areNotListedAsExceptions() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);

        String body = request("GET", "/api/reconciliation/exceptions", a.token(), null).body();

        assertThat(body).contains("BANK FEE").doesNotContain("STRIPE TRANSFER").contains("\"ledgerLines\":[]");
    }

    @Test
    void anotherBusinessHasNoExceptions() throws Exception {
        Business a = newBusiness();
        Business b = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);

        assertThat(request("GET", "/api/reconciliation/exceptions", b.token(), null).body())
                .isEqualTo("{\"currency\":\"USD\",\"bankTransactions\":[],\"ledgerLines\":[]}");
    }

    
    private HttpResponse<String> postJson(String path, String token, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Finds the id of an unmatched bank line by its description (the JSON lists id, date, description in that order). */
    private String exceptionIdOf(Business business, String description) throws Exception {
        String body = request("GET", "/api/reconciliation/exceptions", business.token(), null).body();
        Matcher found = Pattern.compile("\"id\":\"([0-9a-f-]{36})\",\"date\":\"[^\"]*\",\"description\":\""
                + Pattern.quote(description) + "\"").matcher(body);
        assertThat(found.find()).as("exception line " + description).isTrue();
        return found.group(1);
    }

    private static String recordPath(String bankTransactionId) {
        return "/api/reconciliation/exceptions/bank/" + bankTransactionId + "/record";
    }

    @Test
    void recordingABankLine_postsTheEntry_matchesIt_andRemovesItFromTheExceptions() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        String feeId = exceptionIdOf(a, "BANK FEE");

        HttpResponse<String> recorded = postJson(recordPath(feeId), a.token(),
                "{\"accountCode\":\"5000\",\"description\":\"Monthly bank fee\"}");

        assertThat(recorded.statusCode()).isEqualTo(201);
        assertThat(recorded.body()).contains("\"journalEntryId\"").contains("\"matchId\"")
                .contains("\"accountCode\":\"5000\"");

        String exceptions = request("GET", "/api/reconciliation/exceptions", a.token(), null).body();
        assertThat(exceptions).doesNotContain("BANK FEE").contains("OFFICE SUPPLIES, INC");

        String matches = request("GET", "/api/reconciliation/matches", a.token(), null).body();
        assertThat(matches).contains("\"bankDescription\":\"BANK FEE\"")
                .contains("\"ledgerDescription\":\"Monthly bank fee\"")
                .contains("\"rule\":\"MANUAL\"");
    }

    @Test
    void recordingTheSameBankLineTwice_isRefusedTheSecondTime() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        String feeId = exceptionIdOf(a, "BANK FEE");
        String body = "{\"accountCode\":\"5000\"}";

        assertThat(postJson(recordPath(feeId), a.token(), body).statusCode()).isEqualTo(201);

        HttpResponse<String> second = postJson(recordPath(feeId), a.token(), body);
        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(second.body()).contains("already matched");
    }

    @Test
    void anotherBusinessCannotRecordMyBankLine() throws Exception {
        Business a = newBusiness();
        Business b = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        String feeId = exceptionIdOf(a, "BANK FEE");

        assertThat(postJson(recordPath(feeId), b.token(), "{\"accountCode\":\"5000\"}").statusCode())
                .isEqualTo(404);
        assertThat(request("GET", "/api/reconciliation/exceptions", a.token(), null).body())
                .contains("BANK FEE");
    }

    @Test
    void anAccountCodeThatDoesNotExist_isRefusedWithAClearMessage() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        String feeId = exceptionIdOf(a, "BANK FEE");

        HttpResponse<String> response = postJson(recordPath(feeId), a.token(), "{\"accountCode\":\"9999\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("no account with code 9999");
    }

    @Test
    void aBlankAccountCode_isRefused() throws Exception {
        Business a = newBusiness();
        postStripePayout(a.tenantId());
        uploadStatement(a);
        String feeId = exceptionIdOf(a, "BANK FEE");

        assertThat(postJson(recordPath(feeId), a.token(), "{\"accountCode\":\"\"}").statusCode()).isEqualTo(400);
    }

    @Test
    void recordingWithoutALogin_isRefused() throws Exception {
        assertThat(postJson(recordPath(UUID.randomUUID().toString()), null, "{\"accountCode\":\"5000\"}").statusCode())
                .isEqualTo(401);
    }
}