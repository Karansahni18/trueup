package com.karan.trueup.auth.google;

/** What Google told us about the person, after its signature and all the claims were checked. */
public record GoogleIdentity(String subject, String email, boolean emailVerified, String name) {
}
