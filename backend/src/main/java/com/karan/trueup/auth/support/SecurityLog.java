package com.karan.trueup.auth.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Writes the security log. Never put a password, a code or a token in the detail. */
@Component
public class SecurityLog {

    public static final String SIGNED_UP = "SIGNED_UP";
    public static final String SIGNED_IN = "SIGNED_IN";
    public static final String SIGN_IN_FAILED = "SIGN_IN_FAILED";
    public static final String ACCOUNT_LOCKED = "ACCOUNT_LOCKED";
    public static final String SIGNED_OUT = "SIGNED_OUT";
    public static final String SESSION_REVOKED = "SESSION_REVOKED";
    public static final String TOKEN_REUSE = "TOKEN_REUSE_DETECTED";
    public static final String PASSWORD_CHANGED = "PASSWORD_CHANGED";
    public static final String PASSWORD_RESET = "PASSWORD_RESET";
    public static final String PASSWORD_REMOVED = "PASSWORD_REMOVED";
    public static final String GOOGLE_LINKED = "GOOGLE_LINKED";
    public static final String CONTACT_VERIFIED = "CONTACT_VERIFIED";

    private static final Logger log = LoggerFactory.getLogger(SecurityLog.class);

    private final AuthEventRepository repository;
    private final Clock clock;

    public SecurityLog(AuthEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public void record(UUID userId, String type, String detail, ClientInfo client) {
        repository.save(new AuthEvent(userId, type, detail, client, clock.instant()));
        log.info("security event type={} user={} ip={}", type, userId, client.ip());
    }

    public List<AuthEvent> recent(UUID userId) {
        return repository.findTop30ByUserIdOrderByCreatedAtDesc(userId);
    }
}
