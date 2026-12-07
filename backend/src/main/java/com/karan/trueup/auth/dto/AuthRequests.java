package com.karan.trueup.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** The smaller request bodies of the sign-in API, kept together. */
public final class AuthRequests {

    private AuthRequests() {
    }

    /** channel is "sms" or "email"; purpose is "login" (default) or "reset"; country helps read local numbers. */
    public record CodeRequest(
            @NotBlank @Pattern(regexp = "(?i)sms|email") String channel,
            @NotBlank @Size(max = 320) String destination,
            @Size(max = 2) String country,
            @Pattern(regexp = "(?i)login|reset") String purpose) {
    }

    public record CodeVerification(
            @NotNull UUID challengeId,
            @NotBlank @Pattern(regexp = "[0-9]{6}") String code) {
    }

    public record PasswordReset(
            @NotNull UUID challengeId,
            @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
            @NotBlank @Size(max = 200) String newPassword) {
    }

    public record CompleteSignup(
            @NotBlank @Size(max = 200) String businessName,
            @Size(max = 120) String fullName,
            @Size(max = 2) String country,
            @Size(max = 20) String gstin) {
    }

    public record ProfileUpdate(@NotBlank @Size(max = 120) String fullName) {
    }

    public record BusinessUpdate(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 20) String gstin) {
    }

    public record PasswordChange(
            @Size(max = 200) String currentPassword,
            @NotBlank @Size(max = 200) String newPassword) {
    }

    /** channel is "sms" or "email": the phone or email to add to the signed-in account. */
    public record ContactCodeRequest(
            @NotBlank @Pattern(regexp = "(?i)sms|email") String channel,
            @NotBlank @Size(max = 320) String destination,
            @Size(max = 2) String country) {
    }
}
