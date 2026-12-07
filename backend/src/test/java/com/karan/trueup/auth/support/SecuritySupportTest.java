package com.karan.trueup.auth.support;

import com.karan.trueup.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The small building blocks the sign-in code stands on. */
class SecuritySupportTest {

    private static final String SECRET = "unit-test-secret-0123456789abcdef0123456789abcdef";

    record Note(String text, int number) {
    }

    /** A clock the test can move forward. */
    private static final class MovableClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-07T10:00:00Z"));

        void advance(Duration by) {
            now.updateAndGet(current -> current.plus(by));
        }

        @Override
        public Instant instant() {
            return now.get();
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }

    private final MovableClock clock = new MovableClock();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final TokenSealer sealer = new TokenSealer(SECRET, jsonMapper, clock);

    // ------------------------------------------------------------------ sealed cookies

    @Test
    void aSealedTokenOpensAgain_andHidesWhatIsInside() {
        String token = sealer.seal("signup", new Note("+919876543210", 7), Duration.ofMinutes(5));

        assertThat(token).doesNotContain("9876543210");
        assertThat(sealer.open("signup", token, Note.class)).contains(new Note("+919876543210", 7));
    }

    @Test
    void sealingTheSameThingTwice_givesDifferentTokens() {
        Note note = new Note("same", 1);

        assertThat(sealer.seal("signup", note, Duration.ofMinutes(5)))
                .isNotEqualTo(sealer.seal("signup", note, Duration.ofMinutes(5)));
    }

    @Test
    void aSealedTokenIsRefused_whenItIsUsedForAnotherPurpose_changed_expired_orFromAnotherServer() {
        String token = sealer.seal("signup", new Note("x", 1), Duration.ofMinutes(5));

        assertThat(sealer.open("oauth-google", token, Note.class)).as("wrong purpose").isEmpty();

        char flipped = token.charAt(20) == 'A' ? 'B' : 'A';
        String tampered = token.substring(0, 20) + flipped + token.substring(21);
        assertThat(sealer.open("signup", tampered, Note.class)).as("one character changed").isEmpty();

        TokenSealer otherServer = new TokenSealer(SECRET.replace('u', 'v'), jsonMapper, clock);
        assertThat(otherServer.open("signup", token, Note.class)).as("another secret").isEmpty();

        clock.advance(Duration.ofMinutes(5));
        assertThat(sealer.open("signup", token, Note.class)).as("expired").isEmpty();
    }

    @Test
    void garbageIsRefusedQuietly() {
        assertThat(sealer.open("signup", null, Note.class)).isEmpty();
        assertThat(sealer.open("signup", "", Note.class)).isEmpty();
        assertThat(sealer.open("signup", "not base64 !!", Note.class)).isEmpty();
        assertThat(sealer.open("signup", "c2hvcnQ", Note.class)).isEmpty();
        assertThat(sealer.open("signup", "A".repeat(5000), Note.class)).isEmpty();
    }

    // ------------------------------------------------------------------ rate limiter

    @Test
    void theLimiterAllowsUpToTheLimit_thenRefuses_thenForgetsWhenTheWindowEnds() {
        RateLimiter limiter = new RateLimiter(clock);
        Duration window = Duration.ofMinutes(1);

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire("k", 3, window)).isTrue();
        }
        assertThat(limiter.tryAcquire("k", 3, window)).isFalse();
        assertThat(limiter.tryAcquire("another-key", 3, window)).as("keys are separate").isTrue();
        assertThatThrownBy(() -> limiter.check("k", 3, window))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isBetween(1L, 60L));

        clock.advance(window);
        assertThat(limiter.tryAcquire("k", 3, window)).isTrue();
    }

    @Test
    void failuresCanBeCountedAndChecked_withoutSpendingAnAttempt() {
        RateLimiter limiter = new RateLimiter(clock);

        assertThat(limiter.isBlocked("login", 2)).isFalse();
        limiter.record("login", Duration.ofMinutes(15));
        assertThat(limiter.isBlocked("login", 2)).isFalse();
        limiter.record("login", Duration.ofMinutes(15));
        assertThat(limiter.isBlocked("login", 2)).isTrue();
        assertThat(limiter.isBlocked("login", 2)).as("checking does not count").isTrue();

        limiter.reset("login");
        assertThat(limiter.isBlocked("login", 2)).isFalse();
    }

    // ------------------------------------------------------------------ GSTIN

    @Test
    void aGstinIsValid_onlyWithTheRightShapeAndCheckCharacter() {
        assertThat(Gstin.isValid("27AAPFU0939F1ZV")).isTrue();
        assertThat(Gstin.isValid(Gstin.normalize(" 27aapfu0939f1zv "))).isTrue();

        assertThat(Gstin.isValid("27AAPFU0939F1ZX")).as("wrong check character").isFalse();
        assertThat(Gstin.isValid("27AAPFU0938F1ZV")).as("one digit mistyped").isFalse();
        assertThat(Gstin.isValid("27AAPFU0939F1Z")).as("too short").isFalse();
        assertThat(Gstin.isValid("AAAAPFU0939F1ZV")).as("state code must be digits").isFalse();
        assertThat(Gstin.isValid(null)).isFalse();
    }

    // ------------------------------------------------------------------ passwords

    @Test
    void passwordsMustBeLongEnough_notFamous_andNotBuiltFromThePersonsOwnDetails() {
        assertThatCode(() -> PasswordPolicy.check("correct horse battery", "asha@rao.in")).doesNotThrowAnyException();
        assertThatCode(() -> PasswordPolicy.check("Str0ngPass!")).doesNotThrowAnyException();

        assertThatThrownBy(() -> PasswordPolicy.check("nine-char")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check(null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check("Password@123")).as("famous").isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check("ababababababab")).as("two letters").isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check("x".repeat(73) + "abcd")).as("longer than BCrypt reads")
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check("asharao-2026!", "asharao@example.in")).as("their email")
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check("my9876543210pw", null, "+919876543210")).as("their phone")
                .isInstanceOf(BadRequestException.class);
    }

    // ------------------------------------------------------------------ phone numbers and countries

    @Test
    void phoneNumbersAreNormalised_masked_andLimitedToSupportedCountries() {
        Countries countries = new Countries(AuthProperties.defaults());
        PhoneNumbers phones = new PhoneNumbers(countries);

        assertThat(phones.normalize("98765 43210", "IN")).isEqualTo("+919876543210");
        assertThat(phones.normalize("09876543210", "IN")).isEqualTo("+919876543210");
        assertThat(phones.normalize("+91-98765-43210", "US")).as("a full number ignores the hint").isEqualTo("+919876543210");
        assertThat(phones.normalize("(415) 555-2671", "US")).isEqualTo("+14155552671");

        assertThatThrownBy(() -> phones.normalize("12345", "IN")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> phones.normalize("+33 6 12 34 56 78", "IN"))
                .as("France is not in this test's allowed list").isInstanceOf(BadRequestException.class);

        assertThat(PhoneNumbers.mask("+919876543210")).isEqualTo("+91 ••••••3210");
        assertThat(PhoneNumbers.maskEmail("owner@acme.in")).startsWith("o•").endsWith("@acme.in").doesNotContain("owner");
    }

    @Test
    void aCountryDecidesTheCurrency_andIndiaIsTheDefault() {
        Countries countries = new Countries(AuthProperties.defaults());

        assertThat(countries.resolve(null).code()).isEqualTo("IN");
        assertThat(countries.resolve(" ").currency()).isEqualTo("INR");
        assertThat(countries.resolve("ae").currency()).isEqualTo("AED");
        assertThat(countries.resolve("GB").dialCode()).isEqualTo("+44");
        assertThatThrownBy(() -> countries.resolve("ZZ")).isInstanceOf(BadRequestException.class);
    }
}
