package com.karan.trueup.auth.otp;

import com.karan.trueup.auth.delivery.DeliveryException;
import com.karan.trueup.auth.delivery.EmailSender;
import com.karan.trueup.auth.delivery.SmsSender;
import com.karan.trueup.auth.support.AuthProperties;
import com.karan.trueup.auth.support.ClientInfo;
import com.karan.trueup.auth.support.Keys;
import com.karan.trueup.auth.support.PhoneNumbers;
import com.karan.trueup.auth.support.RateLimiter;
import com.karan.trueup.auth.support.TooManyRequestsException;
import com.karan.trueup.common.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * One-time codes. The rules that keep a six-digit code safe:
 * it lives for minutes, works once, dies after a few wrong guesses, is stored only as a keyed hash,
 * and only a handful can be sent to one phone or email per hour.
 */
@Service
public class OtpService {

    public static final int CODE_DIGITS = 6;
    public static final String WRONG_CODE = "That code is wrong or has expired. Check it, or ask for a new one.";

    private static final Logger log = LoggerFactory.getLogger(OtpService.class);

    /** What the web app is told after asking for a code. devCode is only ever set in development. */
    public record Sent(UUID challengeId, int expiresInSeconds, int resendAfterSeconds, String sentTo,
                       String devCode) {
    }

    /** A code that was correct: this channel and destination are now proven to belong to the caller. */
    public record Verified(OtpChannel channel, String destination, OtpPurpose purpose) {
    }

    private final OtpChallengeRepository challenges;
    private final SmsSender smsSender;
    private final EmailSender emailSender;
    private final RateLimiter rateLimiter;
    private final AuthProperties properties;
    private final Clock clock;
    private final byte[] hashKey;

    public OtpService(OtpChallengeRepository challenges, SmsSender smsSender, EmailSender emailSender,
                      RateLimiter rateLimiter, AuthProperties properties, Clock clock,
                      @Value("${trueup.jwt.secret}") String secret) {
        this.challenges = challenges;
        this.smsSender = smsSender;
        this.emailSender = emailSender;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.clock = clock;
        this.hashKey = Keys.derive(secret, "trueup/otp/v1");
    }

    /** True if codes for this channel really leave the building (false in development). */
    public boolean isDelivered(OtpChannel channel) {
        return channel == OtpChannel.SMS ? smsSender.isReal() : emailSender.isReal();
    }

    /**
     * Makes a code and sends it. With deliver=false nothing is sent, but the answer looks exactly the same:
     * that is how "forgot password" avoids revealing whether an email has an account.
     */
    @Transactional
    public Sent request(OtpChannel channel, String destination, OtpPurpose purpose, ClientInfo client,
                        boolean deliver) {
        Instant now = clock.instant();
        if (client.ip() != null) {
            rateLimiter.check("otp-send-ip:" + client.ip(), properties.otpMaxPerHourPerIp(), Duration.ofHours(1));
        }

        Optional<OtpChallenge> latest = challenges.findFirstByDestinationOrderByCreatedAtDesc(destination);
        if (latest.isPresent()) {
            long sinceLast = Duration.between(latest.get().getCreatedAt(), now).getSeconds();
            if (sinceLast < properties.otpResendSeconds()) {
                throw new TooManyRequestsException("Please wait a few seconds before asking for another code.",
                        properties.otpResendSeconds() - sinceLast);
            }
        }
        if (challenges.countByDestinationAndCreatedAtAfter(destination, now.minus(Duration.ofHours(1)))
                >= properties.otpMaxPerHour()) {
            throw new TooManyRequestsException("Too many codes were sent. Please try again in an hour.", 3600);
        }

        challenges.retireOlder(destination, purpose, now);

        UUID id = UUID.randomUUID();
        String code = Keys.randomDigits(CODE_DIGITS);
        challenges.save(new OtpChallenge(id, channel, destination, purpose, hash(id, code), client.ip(), now,
                now.plusSeconds(properties.otpTtlSeconds())));

        int validMinutes = Math.max(1, properties.otpTtlSeconds() / 60);
        if (deliver) {
            try {
                if (channel == OtpChannel.SMS) {
                    smsSender.sendCode(destination, code, validMinutes);
                } else {
                    emailSender.sendCode(destination, code, validMinutes);
                }
            } catch (DeliveryException ex) {
                log.error("Could not deliver a code by {}: {}", channel, ex.getMessage());
                throw new BadRequestException("We couldn't send the code just now. Please try again in a minute.");
            }
        }

        String sentTo = channel == OtpChannel.SMS ? PhoneNumbers.mask(destination) : PhoneNumbers.maskEmail(destination);
        // Showing the code on screen is only possible when it was never really sent anywhere.
        boolean echo = deliver && properties.devEchoCodes() && !isDelivered(channel);
        return new Sent(id, properties.otpTtlSeconds(), properties.otpResendSeconds(), sentTo, echo ? code : null);
    }

    /**
     * Checks a code. Every try is counted and saved, right or wrong; the caller turns "empty" into an error.
     * The same vague answer is given for wrong, expired, used and unknown codes.
     * Runs in its own transaction, so a counted guess stays counted whatever the caller does next.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Verified> verify(UUID challengeId, String code, OtpPurpose expectedPurpose) {
        if (challengeId == null || code == null || !code.matches("\\d{" + CODE_DIGITS + "}")) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<OtpChallenge> found = challenges.findForVerification(challengeId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        OtpChallenge challenge = found.get();
        if (challenge.getPurpose() != expectedPurpose || !challenge.canBeTried(now, properties.otpMaxAttempts())) {
            return Optional.empty();
        }
        challenge.countAttempt();
        if (!Keys.constantTimeEquals(challenge.getCodeHash(), hash(challengeId, code))) {
            return Optional.empty();
        }
        challenge.consume(now);
        return Optional.of(new Verified(challenge.getChannel(), challenge.getDestination(), challenge.getPurpose()));
    }

    /** Keyed, so even someone holding a copy of the database cannot try all million codes offline. */
    private String hash(UUID challengeId, String code) {
        return Keys.hex(Keys.hmacSha256(hashKey, (challengeId + ":" + code).getBytes(StandardCharsets.UTF_8)));
    }

    /** Old codes are useless; they are removed after a day (the hourly limit only needs the last hour). */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 600_000)
    @Transactional
    public void removeOldChallenges() {
        challenges.deleteOlderThan(clock.instant().minus(Duration.ofDays(1)));
    }
}
