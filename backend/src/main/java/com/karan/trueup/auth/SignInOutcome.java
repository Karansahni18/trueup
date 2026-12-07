package com.karan.trueup.auth;

import com.karan.trueup.auth.session.SessionService;

/** Either the person is in, or they are new and must finish signing up (ticket set, session null). */
public record SignInOutcome(SessionService.Issued session, String signupTicket, SignupTicket pending) {

    public static SignInOutcome signedIn(SessionService.Issued session) {
        return new SignInOutcome(session, null, null);
    }

    public static SignInOutcome needsSignup(String sealedTicket, SignupTicket ticket) {
        return new SignInOutcome(null, sealedTicket, ticket);
    }

    public boolean isSignedIn() {
        return session != null;
    }
}
