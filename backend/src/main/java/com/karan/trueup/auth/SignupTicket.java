package com.karan.trueup.auth;

/**
 * Proof, carried in an encrypted cookie for a few minutes, that somebody verified a phone, an email
 * or a Google account that has no TrueUp account yet. Finishing the sign-up needs this ticket.
 */
public record SignupTicket(String method, String email, String phone, String googleSubject, String fullName) {

    public static final String PURPOSE = "signup";
    public static final String PHONE = "PHONE";
    public static final String EMAIL = "EMAIL";
    public static final String GOOGLE = "GOOGLE";
}
