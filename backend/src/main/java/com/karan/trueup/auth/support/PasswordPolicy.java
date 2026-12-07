package com.karan.trueup.auth.support;

import com.karan.trueup.common.exception.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Length matters far more than symbols, so the rule is simple: long enough, not a famous password,
 * and not built from the person's own email or phone.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    /** BCrypt silently ignores everything after 72 bytes, so longer passwords are refused, not truncated. */
    public static final int MAX_BYTES = 72;

    private static final Set<String> COMMON = Set.of(
            "password", "password1", "password12", "password123", "password1234", "passw0rd", "p@ssw0rd",
            "p@ssword", "p@ssword1", "p@ssw0rd1", "p@ssw0rd123", "password@123", "pass@123", "pass@1234",
            "admin@123", "admin@1234", "admin12345", "administrator", "welcome123", "welcome@123", "welcome1234",
            "india@123", "india@1234", "india12345", "bharat@123", "qwerty123", "qwerty1234", "qwertyuiop",
            "1q2w3e4r5t", "1qaz2wsx3edc", "qazwsxedc", "asdfghjkl", "zxcvbnm123", "iloveyou12", "iloveyou123",
            "letmein123", "changeme123", "abcd@1234", "abc@12345", "abcdefghij", "abcd123456", "a1b2c3d4e5",
            "1234567890", "0123456789", "0987654321", "9876543210", "12345678910", "123456789a", "1122334455",
            "1234512345", "sachin@123", "krishna@123", "ganesh@123", "mumbai@123", "delhi@1234", "test@12345",
            "trueup@123", "trueup1234", "monkey1234", "dragon1234", "football123", "superman123", "sunshine123");

    private PasswordPolicy() {
    }

    /** Throws with a message the person can act on. The hints are their email, phone or name, if known. */
    public static void check(String password, String... personalHints) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new BadRequestException("Use a password of at least " + MIN_LENGTH + " characters.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new BadRequestException("That password is too long. Use at most " + MAX_BYTES + " characters.");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower) || lower.chars().distinct().count() < 4) {
            throw new BadRequestException("That password is too easy to guess. Try a longer phrase.");
        }
        for (String hint : personalHints) {
            if (hint == null) {
                continue;
            }
            String piece = hint.toLowerCase(Locale.ROOT);
            int at = piece.indexOf('@');
            if (at > 0) {
                piece = piece.substring(0, at);
            }
            piece = piece.replaceAll("[^a-z0-9]", "");
            if (piece.length() > 10 && piece.chars().allMatch(Character::isDigit)) {
                // A phone number: people write it without the country code, so compare the last ten digits.
                piece = piece.substring(piece.length() - 10);
            }
            if (piece.length() >= 5 && lower.replaceAll("[^a-z0-9]", "").contains(piece)) {
                throw new BadRequestException("Don't build your password from your own email, phone or name.");
            }
        }
    }
}
