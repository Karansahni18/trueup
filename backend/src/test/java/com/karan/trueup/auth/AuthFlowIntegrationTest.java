package com.karan.trueup.auth;

import com.karan.trueup.TestcontainersConfiguration;
import com.karan.trueup.auth.google.GoogleAuthController;
import com.karan.trueup.auth.google.GoogleAuthException;
import com.karan.trueup.auth.google.GoogleIdentity;
import com.karan.trueup.auth.google.GoogleOAuthClient;
import org.junit.jupiter.api.Test;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signs up and signs in over real HTTP against a real database, the way a browser would:
 * phone codes, email codes, passwords, Google, refresh cookies, sign-out and the cross-site check.
 * Codes come back in the response only because the test configuration turns on the development switch
 * and no SMS or email provider is configured.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, AuthFlowIntegrationTest.FakeGoogle.class})
class AuthFlowIntegrationTest {

    /** Stands in for Google: the state, nonce and PKCE handling in our own code is what is under test. */
    @TestConfiguration
    static class FakeGoogle {

        static volatile GoogleIdentity nextIdentity;
        static volatile String lastNonce;
        static volatile String lastChallenge;
        static volatile String lastVerifier;

        @Bean
        @Primary
        GoogleOAuthClient fakeGoogleOAuthClient() {
            return new GoogleOAuthClient() {
                @Override
                public boolean isConfigured() {
                    return true;
                }

                @Override
                public String authorizationUrl(String state, String nonce, String codeChallenge) {
                    lastNonce = nonce;
                    lastChallenge = codeChallenge;
                    return "https://accounts.google.test/auth?state=" + state;
                }

                @Override
                public GoogleIdentity exchange(String code, String codeVerifier, String expectedNonce) {
                    if (!"good-code".equals(code) || !expectedNonce.equals(lastNonce)) {
                        throw new GoogleAuthException("rejected by the fake");
                    }
                    lastVerifier = codeVerifier;
                    return nextIdentity;
                }
            };
        }
    }

    /** A response plus the cookies it set. */
    record Reply(int status, String body, Map<String, String> cookies, HttpResponse<String> raw) {

        String json(String field) {
            Matcher matcher = Pattern.compile("\"" + field + "\":\"([^\"]*)\"").matcher(body);
            return matcher.find() ? matcher.group(1) : null;
        }

        String cookieHeader(String name) {
            return raw.headers().allValues("Set-Cookie").stream()
                    .filter(header -> header.startsWith(name + "=")).findFirst().orElse(null);
        }
    }

    @Value("${local.server.port}")
    int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private Reply call(String method, String path, String json, String bearer, Map<String, String> cookies,
                       String... extraHeaders) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        if (json != null) {
            builder.header("Content-Type", "application/json");
        }
        if (cookies != null && !cookies.isEmpty()) {
            StringBuilder header = new StringBuilder();
            cookies.forEach((name, value) -> header.append(name).append('=').append(value).append("; "));
            builder.header("Cookie", header.toString());
        }
        for (int i = 0; i + 1 < extraHeaders.length; i += 2) {
            builder.header(extraHeaders[i], extraHeaders[i + 1]);
        }
        builder.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());

        Map<String, String> set = new LinkedHashMap<>();
        for (String header : response.headers().allValues("Set-Cookie")) {
            String pair = header.split(";", 2)[0];
            int equals = pair.indexOf('=');
            set.put(pair.substring(0, equals), pair.substring(equals + 1));
        }
        return new Reply(response.statusCode(), response.body(), set, response);
    }

    private Reply post(String path, String json) throws Exception {
        return call("POST", path, json, null, null);
    }

    private static String newPhone() {
        return "98765" + String.format("%05d", ThreadLocalRandom.current().nextInt(100_000));
    }

    private static String newEmail() {
        return "person-" + UUID.randomUUID() + "@flows.test";
    }

    private Reply requestSmsCode(String phone) throws Exception {
        return post("/api/auth/code/request",
                "{\"channel\":\"sms\",\"destination\":\"" + phone + "\",\"country\":\"IN\"}");
    }

    private Reply requestEmailCode(String email, String purpose) throws Exception {
        return post("/api/auth/code/request",
                "{\"channel\":\"email\",\"destination\":\"" + email + "\",\"purpose\":\"" + purpose + "\"}");
    }

    private Reply verify(Reply sent, String code) throws Exception {
        return post("/api/auth/code/verify",
                "{\"challengeId\":\"" + sent.json("challengeId") + "\",\"code\":\"" + code + "\"}");
    }

    private Reply completeSignup(Reply verified, String business) throws Exception {
        return call("POST", "/api/auth/signup",
                "{\"businessName\":\"" + business + "\",\"fullName\":\"Asha Rao\",\"country\":\"IN\"}",
                null, Map.of("trueup_signup", verified.cookies().get("trueup_signup")));
    }

    /** A brand-new person who signed up by phone. The reply holds their access token and refresh cookie. */
    private Reply signUpByPhone(String phone) throws Exception {
        Reply sent = requestSmsCode(phone);
        assertThat(sent.status()).isEqualTo(200);
        Reply verified = verify(sent, sent.json("devCode"));
        assertThat(verified.json("status")).isEqualTo("SIGNUP_REQUIRED");
        Reply done = completeSignup(verified, "Chai Point");
        assertThat(done.status()).isEqualTo(201);
        return done;
    }

    private Reply register(String email) throws Exception {
        return post("/api/auth/register",
                "{\"businessName\":\"Kirana Co\",\"email\":\"" + email + "\",\"password\":\"Str0ngPass!\"}");
    }

    /** Verifies a code in the same browser that registered: it still holds the registration cookie. */
    private Reply verifyInSameBrowser(Reply registered, Reply sent) throws Exception {
        return call("POST", "/api/auth/code/verify",
                "{\"challengeId\":\"" + sent.json("challengeId") + "\",\"code\":\"" + sent.json("devCode") + "\"}",
                null, Map.of("trueup_reg", registered.cookies().get("trueup_reg")));
    }

    private Reply me(String accessToken) throws Exception {
        return call("GET", "/api/me", null, accessToken, null);
    }

    // ------------------------------------------------------------------ phone

    @Test
    void aNewPhoneNumber_verifiesWithACode_namesTheBusiness_andIsSignedIn() throws Exception {
        String phone = newPhone();

        Reply sent = requestSmsCode(phone);
        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.json("sentTo")).startsWith("+91 ").endsWith(phone.substring(6));
        assertThat(sent.body()).as("the full number is never echoed back").doesNotContain(phone);

        Reply verified = verify(sent, sent.json("devCode"));
        assertThat(verified.status()).isEqualTo(200);
        assertThat(verified.json("status")).isEqualTo("SIGNUP_REQUIRED");
        assertThat(verified.body()).doesNotContain("accessToken");
        assertThat(verified.cookieHeader("trueup_signup"))
                .contains("HttpOnly").contains("SameSite=Strict").contains("Path=/api/auth");

        Reply done = completeSignup(verified, "Chai Point");
        assertThat(done.status()).isEqualTo(201);
        assertThat(done.json("status")).isEqualTo("AUTHENTICATED");
        assertThat(done.cookieHeader("trueup_rt"))
                .contains("HttpOnly").contains("SameSite=Strict").contains("Path=/api/auth");
        assertThat(done.body()).as("the refresh token only ever travels in the cookie")
                .doesNotContain(done.cookies().get("trueup_rt"));

        Reply me = me(done.json("accessToken"));
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body()).contains("\"phone\":\"+91" + phone + "\"").contains("\"phoneVerified\":true")
                .contains("\"hasPassword\":false").contains("\"name\":\"Chai Point\"")
                .contains("\"country\":\"IN\"").contains("\"currency\":\"INR\"").contains("\"role\":\"OWNER\"");

        // The books of an Indian business are opened in rupees.
        assertThat(call("GET", "/api/accounts", null, done.json("accessToken"), null).body())
                .contains("\"currency\":\"INR\"").doesNotContain("\"currency\":\"USD\"");
    }

    @Test
    void aKnownPhoneNumber_isSignedInStraightAway() throws Exception {
        String phone = newPhone();
        signUpByPhone(phone);

        Reply sent = requestSmsCodeAfterCooldown(phone);
        Reply verified = verify(sent, sent.json("devCode"));

        assertThat(verified.json("status")).isEqualTo("AUTHENTICATED");
        assertThat(verified.cookies()).containsKey("trueup_rt").doesNotContainKey("trueup_signup");
    }

    /** The resend wait is 30 seconds; a second code for the same number needs a different purpose or patience. */
    private Reply requestSmsCodeAfterCooldown(String phone) throws Exception {
        Reply sent = requestSmsCode(phone);
        assertThat(sent.status()).as("asking again at once is refused").isEqualTo(429);
        assertThat(sent.raw().headers().firstValue("Retry-After")).isPresent();
        jdbcAgeChallenges(phone);
        sent = requestSmsCode(phone);
        assertThat(sent.status()).isEqualTo(200);
        return sent;
    }

    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** Pretends the earlier codes for this destination were sent a minute ago. */
    private void jdbcAgeChallenges(String destinationEnding) {
        jdbc.update("update otp_challenges set created_at = created_at - interval '1 minute' "
                + "where destination like ?", "%" + destinationEnding);
    }

    @Test
    void aWrongCode_isRefused_andAfterFiveWrongGuessesEvenTheRightCodeIsDead() throws Exception {
        Reply sent = requestSmsCode(newPhone());
        String right = sent.json("devCode");
        String wrong = right.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 5; i++) {
            Reply reply = verify(sent, wrong);
            assertThat(reply.status()).isEqualTo(400);
            assertThat(reply.cookies()).isEmpty();
        }
        assertThat(verify(sent, right).status()).isEqualTo(400);
    }

    @Test
    void aCodeWorksOnlyOnce() throws Exception {
        Reply sent = requestSmsCode(newPhone());

        assertThat(verify(sent, sent.json("devCode")).status()).isEqualTo(200);
        assertThat(verify(sent, sent.json("devCode")).status()).isEqualTo(400);
    }

    @Test
    void numbersThatCannotReceiveACode_areRefused() throws Exception {
        assertThat(requestSmsCode("011 2345 6789").status()).as("landline").isEqualTo(400);
        assertThat(requestSmsCode("12345").status()).as("not a number").isEqualTo(400);
        assertThat(requestSmsCode("+850 191 234 5678").status()).as("unsupported country").isEqualTo(400);
    }

    @Test
    void signUpCannotBeFinishedWithoutTheTicketCookie_orWithAForgedOne() throws Exception {
        String body = "{\"businessName\":\"Sneaky Ltd\",\"country\":\"IN\"}";

        assertThat(post("/api/auth/signup", body).status()).isEqualTo(401);
        assertThat(call("POST", "/api/auth/signup", body, null, Map.of("trueup_signup", "bm90LWEtdGlja2V0"))
                .status()).isEqualTo(401);
        assertThat(call("GET", "/api/auth/signup", null, null, null).status()).isEqualTo(404);
    }

    // ------------------------------------------------------------------ sessions

    @Test
    void theRefreshCookieIsSwappedOnEveryUse_andAnOldOneEndsTheWholeSession() throws Exception {
        Reply signedUp = signUpByPhone(newPhone());
        String firstCookie = signedUp.cookies().get("trueup_rt");

        Reply refreshed = call("POST", "/api/auth/refresh", null, null, Map.of("trueup_rt", firstCookie));
        assertThat(refreshed.status()).isEqualTo(200);
        String secondCookie = refreshed.cookies().get("trueup_rt");
        assertThat(secondCookie).isNotEqualTo(firstCookie);
        assertThat(me(refreshed.json("accessToken")).status()).isEqualTo(200);

        // Someone replays the first cookie: it was already used, so a copy must have leaked.
        Reply replay = call("POST", "/api/auth/refresh", null, null, Map.of("trueup_rt", firstCookie));
        assertThat(replay.status()).isEqualTo(401);
        assertThat(replay.cookieHeader("trueup_rt")).as("the dead cookie is cleared").contains("Max-Age=0");

        // The real owner is signed out too: the newest cookie and the access token both stop working.
        assertThat(call("POST", "/api/auth/refresh", null, null, Map.of("trueup_rt", secondCookie)).status())
                .isEqualTo(401);
        assertThat(me(refreshed.json("accessToken")).status()).isEqualTo(401);
    }

    @Test
    void signingOut_killsTheCookie_andTheAccessTokenAtOnce() throws Exception {
        Reply signedUp = signUpByPhone(newPhone());
        Map<String, String> cookie = Map.of("trueup_rt", signedUp.cookies().get("trueup_rt"));
        assertThat(me(signedUp.json("accessToken")).status()).isEqualTo(200);

        assertThat(call("POST", "/api/auth/logout", null, null, cookie).status()).isEqualTo(204);

        assertThat(call("POST", "/api/auth/refresh", null, null, cookie).status()).isEqualTo(401);
        assertThat(me(signedUp.json("accessToken")).status()).isEqualTo(401);
    }

    @Test
    void refreshWithoutACookie_orWithGarbage_isRefused() throws Exception {
        assertThat(post("/api/auth/refresh", null).status()).isEqualTo(401);
        assertThat(call("POST", "/api/auth/refresh", null, null, Map.of("trueup_rt", "garbage")).status())
                .isEqualTo(401);
    }

    @Test
    void aPersonSeesTheirDevices_canSignOneOut_andCannotTouchAnyoneElses() throws Exception {
        Reply mine = signUpByPhone(newPhone());
        Reply theirs = signUpByPhone(newPhone());
        String myToken = mine.json("accessToken");

        Reply list = call("GET", "/api/account/sessions", null, myToken, null);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body()).contains("\"current\":true").contains("\"method\":\"PHONE_CODE\"");
        String theirSessionId = call("GET", "/api/account/sessions", null, theirs.json("accessToken"), null)
                .json("id");
        assertThat(list.body()).doesNotContain(theirSessionId);

        assertThat(call("DELETE", "/api/account/sessions/" + theirSessionId, null, myToken, null).status())
                .as("another person's session looks like it does not exist").isEqualTo(404);
        assertThat(me(theirs.json("accessToken")).status()).isEqualTo(200);

        String mySessionId = list.json("id");
        assertThat(call("DELETE", "/api/account/sessions/" + mySessionId, null, myToken, null).status())
                .isEqualTo(204);
        assertThat(me(myToken).status()).isEqualTo(401);

        assertThat(call("GET", "/api/account/activity", null, theirs.json("accessToken"), null).body())
                .contains("SIGNED_UP").contains("SIGNED_IN");
    }

    // ------------------------------------------------------------------ email and password

    @Test
    void anEmailAndPasswordAccount_mustConfirmTheEmail_beforeThePasswordWorks() throws Exception {
        String email = newEmail();
        String credentials = "{\"email\":\"" + email + "\",\"password\":\"Str0ngPass!\"}";

        Reply registered = register(email);
        assertThat(registered.status()).isEqualTo(201);
        assertThat(registered.cookies()).as("registering does not sign anyone in").doesNotContainKey("trueup_rt");

        Reply tooEarly = post("/api/auth/login", credentials);
        assertThat(tooEarly.status()).isEqualTo(403);
        assertThat(tooEarly.json("code")).isEqualTo("EMAIL_NOT_VERIFIED");
        assertThat(tooEarly.cookies()).doesNotContainKey("trueup_rt");

        Reply sent = requestEmailCode(email, "login");
        assertThat(sent.json("sentTo")).contains("@flows.test").doesNotContain(email);
        assertThat(verifyInSameBrowser(registered, sent).json("status")).isEqualTo("AUTHENTICATED");

        Reply login = post("/api/auth/login", credentials);
        assertThat(login.status()).isEqualTo(200);
        assertThat(login.cookies()).containsKey("trueup_rt");
        assertThat(me(login.json("accessToken")).body()).contains("\"emailVerified\":true")
                .contains("\"hasPassword\":true").contains("\"currency\":\"USD\"");
    }

    @Test
    void anAccountFromBeforeEmailConfirmationExisted_keepsItsPassword_whenItsOwnerConfirms() throws Exception {
        String email = newEmail();
        String credentials = "{\"email\":\"" + email + "\",\"password\":\"Str0ngPass!\"}";
        register(email); // long ago, in another browser: the registration cookie is gone

        // Signing in with the right password is refused, but this browser is remembered.
        Reply refused = post("/api/auth/login", credentials);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.cookieHeader("trueup_reg")).contains("HttpOnly").contains("SameSite=Strict");

        Reply sent = requestEmailCode(email, "login");
        assertThat(verifyInSameBrowser(refused, sent).json("status")).isEqualTo("AUTHENTICATED");

        assertThat(post("/api/auth/login", credentials).status()).as("the password still works").isEqualTo(200);

        // A wrong password earns no such cookie.
        String other = newEmail();
        register(other);
        Reply wrong = post("/api/auth/login", "{\"email\":\"" + other + "\",\"password\":\"not-the-password\"}");
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(wrong.cookies()).doesNotContainKey("trueup_reg");
    }

    @Test
    void aPasswordSetBySomeoneWhoNeverProvedTheEmail_stopsExistingWhenTheRealOwnerConfirmsIt() throws Exception {
        String email = newEmail();
        String attackersPassword = "{\"email\":\"" + email + "\",\"password\":\"Str0ngPass!\"}";
        register(email); // the attacker, hoping the victim signs up later

        // The real owner arrives in their own browser and signs in with an emailed code.
        Reply sent = requestEmailCode(email, "login");
        Reply owner = verify(sent, sent.json("devCode"));
        assertThat(owner.json("status")).isEqualTo("AUTHENTICATED");
        assertThat(me(owner.json("accessToken")).body()).contains("\"hasPassword\":false");

        assertThat(post("/api/auth/login", attackersPassword).status())
                .as("the attacker's password must not work").isEqualTo(401);
    }

    @Test
    void wrongPasswords_lockTheAccount_andUnknownEmailsLookExactlyTheSame() throws Exception {
        String email = newEmail();
        register(email);
        String ghost = newEmail();

        for (String who : new String[] {email, ghost}) {
            String wrong = "{\"email\":\"" + who + "\",\"password\":\"not-the-password\"}";
            for (int i = 0; i < 5; i++) {
                Reply reply = post("/api/auth/login", wrong);
                assertThat(reply.status()).as(who).isEqualTo(401);
                assertThat(reply.body()).contains("Invalid email or password.");
            }
            Reply locked = post("/api/auth/login", wrong);
            assertThat(locked.status()).as(who).isEqualTo(429);
            assertThat(locked.raw().headers().firstValue("Retry-After")).isPresent();
        }
        // Even the right password is refused while the account is locked.
        assertThat(post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Str0ngPass!\"}").status())
                .isEqualTo(429);
    }

    @Test
    void weakPasswords_areRefusedAtRegistration() throws Exception {
        for (String weak : new String[] {"short", "password123", "1234567890"}) {
            Reply reply = post("/api/auth/register", "{\"businessName\":\"Kirana Co\",\"email\":\"" + newEmail()
                    + "\",\"password\":\"" + weak + "\"}");
            assertThat(reply.status()).as(weak).isEqualTo(400);
        }
    }

    @Test
    void aForgottenPassword_isResetWithAnEmailedCode_andEveryOldSessionEnds() throws Exception {
        String email = newEmail();
        Reply registered = register(email);
        Reply first = requestEmailCode(email, "login");
        Reply oldSession = verifyInSameBrowser(registered, first);
        assertThat(me(oldSession.json("accessToken")).status()).isEqualTo(200);

        jdbcAgeChallenges(email);
        Reply sent = requestEmailCode(email, "reset");
        assertThat(sent.status()).isEqualTo(200);
        // A sign-in code cannot be used to reset a password, and the other way round.
        assertThat(verify(sent, sent.json("devCode")).status()).isEqualTo(400);

        jdbcAgeChallenges(email);
        sent = requestEmailCode(email, "reset");
        Reply reset = post("/api/auth/password/reset", "{\"challengeId\":\"" + sent.json("challengeId")
                + "\",\"code\":\"" + sent.json("devCode") + "\",\"newPassword\":\"a-much-longer-phrase\"}");
        assertThat(reset.status()).isEqualTo(200);
        assertThat(reset.json("status")).isEqualTo("AUTHENTICATED");

        assertThat(me(oldSession.json("accessToken")).status()).as("old devices are out").isEqualTo(401);
        assertThat(post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Str0ngPass!\"}").status())
                .isEqualTo(401);
        assertThat(post("/api/auth/login", "{\"email\":\"" + email
                + "\",\"password\":\"a-much-longer-phrase\"}").status()).isEqualTo(200);
    }

    @Test
    void askingToResetAnEmailWithNoAccount_looksTheSame_butNoCodeExists() throws Exception {
        Reply sent = requestEmailCode(newEmail(), "reset");

        assertThat(sent.status()).isEqualTo(200);
        assertThat(sent.json("challengeId")).isNotNull();
        assertThat(sent.json("devCode")).as("nothing was sent, so there is nothing to show").isNull();
    }

    @Test
    void changingThePassword_needsTheCurrentOne_andSignsOtherDevicesOut() throws Exception {
        String email = newEmail();
        Reply registered = register(email);
        Reply sent = requestEmailCode(email, "login");
        Reply laptop = verifyInSameBrowser(registered, sent);
        Reply phone = post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"Str0ngPass!\"}");

        Reply wrong = call("POST", "/api/account/password",
                "{\"currentPassword\":\"nope-nope-nope\",\"newPassword\":\"a-much-longer-phrase\"}",
                laptop.json("accessToken"), null);
        assertThat(wrong.status()).isEqualTo(400);

        Reply changed = call("POST", "/api/account/password",
                "{\"currentPassword\":\"Str0ngPass!\",\"newPassword\":\"a-much-longer-phrase\"}",
                laptop.json("accessToken"), null);
        assertThat(changed.status()).isEqualTo(204);

        assertThat(me(laptop.json("accessToken")).status()).as("this device stays in").isEqualTo(200);
        assertThat(me(phone.json("accessToken")).status()).as("the other device is out").isEqualTo(401);
    }

    // ------------------------------------------------------------------ Google

    private Reply googleCallback(Reply start, String code, String state) throws Exception {
        return call("GET", "/api/auth/google/callback?code=" + code + "&state=" + state, null, null,
                Map.of("trueup_oauth", start.cookies().get("trueup_oauth")));
    }

    private static String stateOf(Reply start) {
        String location = start.raw().headers().firstValue("Location").orElseThrow();
        return location.substring(location.indexOf("state=") + 6);
    }

    @Test
    void google_aNewPersonFinishesSigningUp_andNextTimeGoesStraightIn() throws Exception {
        String email = newEmail();
        FakeGoogle.nextIdentity = new GoogleIdentity("sub-" + UUID.randomUUID(), email, true, "Asha Rao");

        Reply start = call("GET", "/api/auth/google/start", null, null, null);
        assertThat(start.status()).isEqualTo(302);
        assertThat(start.cookieHeader("trueup_oauth")).contains("HttpOnly").contains("SameSite=Lax");

        Reply back = googleCallback(start, "good-code", stateOf(start));
        assertThat(back.status()).isEqualTo(302);
        assertThat(back.raw().headers().firstValue("Location")).hasValue("http://localhost:5173/welcome");
        assertThat(back.cookies()).containsKey("trueup_signup").doesNotContainKey("trueup_rt");
        assertThat(GoogleAuthController.s256(FakeGoogle.lastVerifier))
                .as("the verifier sent to Google at the end matches the challenge sent at the start (PKCE)")
                .isEqualTo(FakeGoogle.lastChallenge);

        Reply pending = call("GET", "/api/auth/signup", null, null,
                Map.of("trueup_signup", back.cookies().get("trueup_signup")));
        assertThat(pending.body()).contains("\"method\":\"GOOGLE\"").contains("Asha Rao").doesNotContain(email);

        Reply done = completeSignup(back, "Asha Traders");
        assertThat(done.status()).isEqualTo(201);
        assertThat(me(done.json("accessToken")).body()).contains("\"googleLinked\":true")
                .contains("\"emailVerified\":true").contains("\"email\":\"" + email + "\"");

        Reply again = call("GET", "/api/auth/google/start", null, null, null);
        Reply signedIn = googleCallback(again, "good-code", stateOf(again));
        assertThat(signedIn.raw().headers().firstValue("Location")).hasValue("http://localhost:5173/app");
        assertThat(signedIn.cookies()).containsKey("trueup_rt");
    }

    @Test
    void google_theAnswerIsRefused_unlessItMatchesTheBrowserThatAsked() throws Exception {
        FakeGoogle.nextIdentity = new GoogleIdentity("sub-" + UUID.randomUUID(), newEmail(), true, "Mallory");
        Reply start = call("GET", "/api/auth/google/start", null, null, null);
        String failed = "http://localhost:5173/sign-in?error=google_failed";

        Reply wrongState = googleCallback(start, "good-code", "some-other-state");
        assertThat(wrongState.raw().headers().firstValue("Location")).hasValue(failed);
        assertThat(wrongState.cookies()).doesNotContainKey("trueup_rt").doesNotContainKey("trueup_signup");

        Reply noCookie = call("GET", "/api/auth/google/callback?code=good-code&state=" + stateOf(start),
                null, null, null);
        assertThat(noCookie.raw().headers().firstValue("Location")).hasValue(failed);

        Reply badCode = googleCallback(start, "stolen-code", stateOf(start));
        assertThat(badCode.raw().headers().firstValue("Location")).hasValue(failed);

        Reply cancelled = call("GET", "/api/auth/google/callback?error=access_denied", null, null,
                Map.of("trueup_oauth", start.cookies().get("trueup_oauth")));
        assertThat(cancelled.raw().headers().firstValue("Location"))
                .hasValue("http://localhost:5173/sign-in?error=google_cancelled");
    }

    // ------------------------------------------------------------------ the outer wall

    @Test
    void requestsFromAnotherWebsite_areRefused_evenWithAValidCookie() throws Exception {
        Reply signedUp = signUpByPhone(newPhone());
        Map<String, String> cookie = Map.of("trueup_rt", signedUp.cookies().get("trueup_rt"));

        Reply evil = call("POST", "/api/auth/refresh", null, null, cookie, "Origin", "https://evil.example");
        assertThat(evil.status()).isEqualTo(403);
        assertThat(evil.cookies()).isEmpty();

        Reply fetchMetadata = call("POST", "/api/auth/logout", null, null, cookie, "Sec-Fetch-Site", "cross-site");
        assertThat(fetchMetadata.status()).isEqualTo(403);

        // The same cookie from our own site still works: the refusals above changed nothing.
        Reply own = call("POST", "/api/auth/refresh", null, null, cookie, "Origin", "http://localhost:5173");
        assertThat(own.status()).isEqualTo(200);
    }

    @Test
    void everyAnswerCarriesTheSecurityHeaders_andIsNeverCached() throws Exception {
        Reply reply = call("GET", "/api/auth/config", null, null, null);

        assertThat(reply.status()).isEqualTo(200);
        var headers = reply.raw().headers();
        assertThat(headers.firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(headers.firstValue("X-Frame-Options")).hasValue("DENY");
        assertThat(headers.firstValue("Content-Security-Policy").orElse("")).contains("default-src 'none'");
        assertThat(headers.firstValue("Referrer-Policy")).hasValue("no-referrer");
        assertThat(headers.firstValue("Cache-Control").orElse("")).contains("no-store");
        assertThat(reply.body()).contains("\"google\":true").contains("\"code\":\"IN\"")
                .contains("\"dialCode\":\"+91\"").contains("\"currency\":\"INR\"");
    }

    @Test
    void anAccessTokenIsNotASession_andASignupTicketIsNotAnAccessToken() throws Exception {
        Reply sent = requestSmsCode(newPhone());
        Reply verified = verify(sent, sent.json("devCode"));
        String ticket = verified.cookies().get("trueup_signup");

        assertThat(me(ticket).status()).isEqualTo(401);
        assertThat(call("POST", "/api/auth/refresh", null, null, Map.of("trueup_rt", ticket)).status())
                .isEqualTo(401);
    }
}
