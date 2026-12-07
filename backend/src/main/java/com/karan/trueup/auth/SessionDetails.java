package com.karan.trueup.auth;

import org.springframework.security.core.Authentication;

import java.util.UUID;

/** Which session the current request belongs to. Null for a token that did not come from a sign-in. */
public record SessionDetails(UUID sessionId) {

    public static UUID currentSessionId(Authentication authentication) {
        if (authentication != null && authentication.getDetails() instanceof SessionDetails details) {
            return details.sessionId();
        }
        return null;
    }
}
