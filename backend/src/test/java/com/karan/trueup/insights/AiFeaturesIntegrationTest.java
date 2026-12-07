package com.karan.trueup.insights;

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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The AI features over real HTTP and a real database, with a stand-in for the model:
 * suggestions that learn from what was recorded, a proposed new account, many suggestions at once,
 * and the written briefing with its number check.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, AiFeaturesIntegrationTest.ScriptedAi.class})
class AiFeaturesIntegrationTest {

    /** Answers suggestions by proposing a rent account, and briefings with one honest and one invented line. */
    @TestConfiguration(proxyBeanMethods = false)
    static class ScriptedAi {

        static final AtomicInteger SUGGESTION_CALLS = new AtomicInteger();
        static volatile String briefingAnswer;
        static volatile String lastBriefingFacts;

        @Bean
        @Primary
        AiProvider scriptedAiProvider() {
            return new AiProvider() {
                @Override
                public boolean isAvailable() {
                    return true;
                }

                @Override
                public String complete(String systemPrompt, String userPrompt) {
                    if (userPrompt.startsWith("<facts>")) {
                        lastBriefingFacts = userPrompt;
                        return briefingAnswer;
                    }
                    SUGGESTION_CALLS.incrementAndGet();
                    return "{\"newAccount\":{\"name\":\"Office Rent\",\"type\":\"EXPENSE\"},\"confidence\":\"MEDIUM\","
                            + "\"reason\":\"Rent has no account yet.\",\"description\":\"Shree Properties, office rent\"}";
                }
            };
        }
    }

    private static final String NOVEMBER = String.join("\n",
            "Date,Narration,Chq./Ref.No.,Withdrawal Amt.,Deposit Amt.",
            "04/11/2026,NEFT DR-ICIC0001234-SHREE PROPERTIES-OFFICE RENT,N1,\"45,000.00\",",
            "12/11/2026,NEFT CR-SBIN0004321-MEHTA TEXTILES-INV 2291,N2,,\"1,23,456.78\"") + "\n";

    private static final String DECEMBER = String.join("\n",
            "Date,Narration,Chq./Ref.No.,Withdrawal Amt.,Deposit Amt.",
            "02/12/2026,NEFT DR-ICIC0007777-SHREE PROPERTIES-OFFICE RENT,D1,\"45,000.00\",",
            "03/12/2026,ACH D-AWS INDIA-CLOUD SERVICES,D2,\"3,245.60\",") + "\n";

    @Value("${local.server.port}")
    int port;

    @Autowired
    AuthService authService;

    @Autowired
    JwtService jwtService;

    private final HttpClient client = HttpClient.newHttpClient();

    private String newIndianBusiness() {
        String unique = UUID.randomUUID().toString();
        RegisterResponse registered = authService.register(new RegisterRequest(
                "AI IT " + unique, "ai-" + unique + "@ai.test", "Str0ngPass!", "Asha", "IN"));
        return jwtService.generateToken(registered.userId(), registered.tenantId(), Role.OWNER);
    }

    private HttpResponse<String> send(String method, String path, String token, String contentType, String body)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token);
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void upload(String token, String csv, String name) throws Exception {
        assertThat(send("POST", "/api/bank-imports?filename=" + name, token, "text/csv", csv).statusCode())
                .isEqualTo(201);
    }

    /** The ids of the unmatched bank lines, in the order the API lists them, with each description. */
    private List<String[]> openLines(String token) throws Exception {
        String body = send("GET", "/api/reconciliation/exceptions", token, null, null).body();
        String bank = body.substring(body.indexOf("\"bankTransactions\""), body.indexOf("\"ledgerLines\""));
        Matcher matcher = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"[^{}]*?\"description\":\"([^\"]*)\"").matcher(bank);
        List<String[]> lines = new ArrayList<>();
        while (matcher.find()) {
            lines.add(new String[] {matcher.group(1), matcher.group(2)});
        }
        return lines;
    }

    private String idOf(List<String[]> lines, String descriptionPart) {
        return lines.stream().filter(line -> line[1].contains(descriptionPart)).findFirst().orElseThrow()[0];
    }

    @Test
    void theAiProposesAnAccount_aPersonCreatesAndRecords_andNextMonthItIsRememberedWithoutAi() throws Exception {
        String token = newIndianBusiness();
        upload(token, NOVEMBER, "nov.csv");
        String rentInNovember = idOf(openLines(token), "OFFICE RENT");

        // 1. A new business has no rent account, so the model proposes one. Nothing is created yet.
        String suggestion = send("GET", "/api/reconciliation/exceptions/bank/" + rentInNovember + "/suggestion",
                token, null, null).body();
        assertThat(suggestion).contains("\"source\":\"AI\"")
                .contains("\"newAccount\":{\"code\":\"5200\",\"name\":\"Office Rent\",\"type\":\"EXPENSE\"}")
                .contains("\"description\":\"Shree Properties, office rent\"");
        assertThat(send("GET", "/api/accounts", token, null, null).body()).doesNotContain("Office Rent");

        // 2. The person agrees: creates the account and records the line. Both are their own requests.
        assertThat(send("POST", "/api/accounts", token, "application/json",
                "{\"code\":\"5200\",\"name\":\"Office Rent\",\"type\":\"EXPENSE\"}").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/api/reconciliation/exceptions/bank/" + rentInNovember + "/record", token,
                "application/json", "{\"accountCode\":\"5200\",\"description\":\"Shree Properties, office rent\"}")
                .statusCode()).isEqualTo(201);

        // 3. Next month the same landlord appears with a different reference. No model is asked this time.
        upload(token, DECEMBER, "dec.csv");
        List<String[]> open = openLines(token);
        String rentInDecember = idOf(open, "OFFICE RENT");
        String aws = idOf(open, "AWS");
        int callsBefore = ScriptedAi.SUGGESTION_CALLS.get();

        String remembered = send("GET", "/api/reconciliation/exceptions/bank/" + rentInDecember + "/suggestion",
                token, null, null).body();
        assertThat(remembered).contains("\"source\":\"HISTORY\"").contains("\"accountCode\":\"5200\"")
                .contains("once before");
        assertThat(ScriptedAi.SUGGESTION_CALLS.get()).isEqualTo(callsBefore);

        // 4. All open lines at once: history answers the rent, the model is asked only about the rest.
        String all = send("POST", "/api/reconciliation/exceptions/suggestions", token, "application/json",
                "{\"bankTransactionIds\":[\"" + rentInDecember + "\",\"" + aws + "\",\"" + UUID.randomUUID() + "\"]}")
                .body();
        assertThat(all).contains("\"" + rentInDecember + "\":{\"available\":true,\"accountCode\":\"5200\"")
                .contains("\"" + aws + "\":{\"available\":true").contains("\"source\":\"AI\"");
        assertThat(ScriptedAi.SUGGESTION_CALLS.get()).isEqualTo(callsBefore + 1);
    }

    @Test
    void oneBusinessNeverLearnsFromAnothers_andCannotAskAboutAnothersLines() throws Exception {
        String mine = newIndianBusiness();
        upload(mine, NOVEMBER, "nov.csv");
        String myRent = idOf(openLines(mine), "OFFICE RENT");
        send("POST", "/api/accounts", mine, "application/json",
                "{\"code\":\"5200\",\"name\":\"Office Rent\",\"type\":\"EXPENSE\"}");
        send("POST", "/api/reconciliation/exceptions/bank/" + myRent + "/record", mine, "application/json",
                "{\"accountCode\":\"5200\",\"description\":\"rent\"}");

        String theirs = newIndianBusiness();
        upload(theirs, DECEMBER, "dec.csv");
        String theirRent = idOf(openLines(theirs), "OFFICE RENT");

        assertThat(send("GET", "/api/reconciliation/exceptions/bank/" + theirRent + "/suggestion", theirs, null, null)
                .body()).as("my decision is not their history").doesNotContain("HISTORY");
        assertThat(send("GET", "/api/reconciliation/exceptions/bank/" + theirRent + "/suggestion", mine, null, null)
                .statusCode()).isEqualTo(404);
        assertThat(send("POST", "/api/reconciliation/exceptions/suggestions", mine, "application/json",
                "{\"bankTransactionIds\":[\"" + theirRent + "\"]}").body()).isEqualTo("{}");
    }

    @Test
    void theBriefingStatesTheFacts_andAiWordingIsKeptOnlyWhereItsNumbersAreOurs() throws Exception {
        String token = newIndianBusiness();
        upload(token, NOVEMBER, "nov.csv");
        upload(token, DECEMBER, "dec.csv");

        String plain = send("GET", "/api/insights/briefing", token, null, null).body();
        assertThat(plain).contains("\"source\":\"RULES\"").contains("4 Nov 2026 to 3 Dec 2026")
                .contains("₹1,23,456.78 came in").contains("₹93,245.60 went out")
                .contains("The largest single payment was ₹45,000.00 on 2 Dec 2026")
                .contains("4 bank lines still need an account").contains("\"aiAvailable\":true");

        ScriptedAi.briefingAnswer = "{\"bullets\":["
                + "\"₹1,23,456.78 came in against ₹93,245.60 going out, so the period ended ahead.\","
                + "\"Rent will cost you ₹5,40,000 this year.\","
                + "\"4 bank lines still have no account, so the picture is not complete yet.\"]}";
        String worded = send("GET", "/api/insights/briefing?ai=true", token, null, null).body();
        assertThat(worded).contains("\"source\":\"AI\"").contains("the period ended ahead")
                .contains("the picture is not complete yet")
                .doesNotContain("5,40,000");
        assertThat(ScriptedAi.lastBriefingFacts).contains("money in: ₹1,23,456.78")
                .contains("bank text \"NEFT DR-ICIC0007777-SHREE PROPERTIES-OFFICE RENT\"");

        // If nearly everything the model wrote fails the check, the plain facts are shown instead.
        ScriptedAi.briefingAnswer = "{\"bullets\":[\"You made ₹9,99,999 profit.\",\"Costs fell 80%.\"]}";
        assertThat(send("GET", "/api/insights/briefing?ai=true", token, null, null).body())
                .contains("\"source\":\"RULES\"").contains("did not pass the number check").doesNotContain("9,99,999");
    }

    @Test
    void aBusinessWithNothingImported_getsAGentleEmptyBriefing_andNoModelIsAsked() throws Exception {
        String token = newIndianBusiness();
        ScriptedAi.lastBriefingFacts = null;

        String body = send("GET", "/api/insights/briefing?ai=true", token, null, null).body();

        assertThat(body).contains("\"source\":\"RULES\"").contains("Nothing has been imported yet");
        assertThat(ScriptedAi.lastBriefingFacts).isNull();
    }
}
