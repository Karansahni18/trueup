package com.karan.trueup.auth.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/**
 * Puts a small piece of state into a cookie that the browser can neither read nor change.
 * Encrypted and authenticated with AES-256-GCM. The purpose is bound in, so a cookie sealed
 * for one job is rejected if it is replayed for another, and every seal carries its own expiry.
 */
@Component
public class TokenSealer {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public TokenSealer(@Value("${trueup.jwt.secret}") String secret, JsonMapper jsonMapper, Clock clock) {
        this.key = new SecretKeySpec(Keys.derive(secret, "trueup/seal/v1"), "AES");
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public String seal(String purpose, Object payload, Duration ttl) {
        try {
            byte[] json = jsonMapper.writeValueAsBytes(payload);
            ByteBuffer plain = ByteBuffer.allocate(Long.BYTES + json.length);
            plain.putLong(clock.instant().plus(ttl).getEpochSecond());
            plain.put(json);

            byte[] iv = Keys.randomBytes(IV_BYTES);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            byte[] sealed = cipher.doFinal(plain.array());

            ByteBuffer out = ByteBuffer.allocate(iv.length + sealed.length);
            out.put(iv);
            out.put(sealed);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(out.array());
        } catch (Exception ex) {
            throw new IllegalStateException("Could not seal the token", ex);
        }
    }

    /** Empty if the token is missing, forged, altered, expired, or was sealed for a different purpose. */
    public <T> Optional<T> open(String purpose, String token, Class<T> type) {
        if (token == null || token.isBlank() || token.length() > 4096) {
            return Optional.empty();
        }
        try {
            byte[] raw = Base64.getUrlDecoder().decode(token);
            if (raw.length <= IV_BYTES + Long.BYTES) {
                return Optional.empty();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            ByteBuffer plain = ByteBuffer.wrap(cipher.doFinal(raw, IV_BYTES, raw.length - IV_BYTES));

            long expiresAt = plain.getLong();
            if (clock.instant().getEpochSecond() >= expiresAt) {
                return Optional.empty();
            }
            byte[] json = new byte[plain.remaining()];
            plain.get(json);
            return Optional.of(jsonMapper.readValue(json, type));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }
}
