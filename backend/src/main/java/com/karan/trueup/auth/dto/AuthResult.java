package com.karan.trueup.auth.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The answer to "this code is right" (and to finishing a sign-up).
 * AUTHENTICATED carries an access token; SIGNUP_REQUIRED means the phone or email is new,
 * and the person now needs to tell us about their business.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthResult(String status, String accessToken, String tokenType, Long expiresInSeconds,
                         PendingSignup signup) {

    /** What we already know about someone who is half-way through signing up. Contact details are masked. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PendingSignup(String method, String email, String phone, String fullName) {
    }

    public static AuthResult authenticated(String accessToken, long expiresInSeconds) {
        return new AuthResult("AUTHENTICATED", accessToken, "Bearer", expiresInSeconds, null);
    }

    public static AuthResult signupRequired(PendingSignup signup) {
        return new AuthResult("SIGNUP_REQUIRED", null, null, null, signup);
    }
}
