package com.karan.trueup.auth.session;

import com.karan.trueup.auth.JwtService;
import com.karan.trueup.auth.support.AuthProperties;
import com.karan.trueup.auth.support.ClientInfo;
import com.karan.trueup.auth.support.Keys;
import com.karan.trueup.auth.support.SecurityLog;
import com.karan.trueup.common.exception.NotFoundException;
import com.karan.trueup.common.exception.UnauthorizedException;
import com.karan.trueup.tenant.User;
import com.karan.trueup.tenant.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Sessions work like this: the access token lasts minutes and is kept in memory by the web app.
 * The refresh token lasts days, sits in an HttpOnly cookie, and is swapped for a new one every time it is used.
 * If an already-swapped token ever comes back, a copy must have been stolen, so the whole session is ended.
 */
@Service
public class SessionService {

    public static final String METHOD_PASSWORD = "PASSWORD";
    public static final String METHOD_EMAIL_CODE = "EMAIL_CODE";
    public static final String METHOD_PHONE_CODE = "PHONE_CODE";
    public static final String METHOD_GOOGLE = "GOOGLE";

    private static final String SESSION_ENDED = "Your session has ended. Please sign in again.";
    private static final int REFRESH_TOKEN_BYTES = 32;

    /** What the browser needs after signing in. The refresh token goes into a cookie, never into the page. */
    public record Issued(String accessToken, long expiresInSeconds, String refreshToken, UUID sessionId) {
    }

    private final AuthSessionRepository sessions;
    private final UserRepository users;
    private final JwtService jwtService;
    private final SecurityLog securityLog;
    private final Clock clock;
    private final Duration idle;
    private final Duration max;

    public SessionService(AuthSessionRepository sessions, UserRepository users, JwtService jwtService,
                          SecurityLog securityLog, AuthProperties properties, Clock clock) {
        this.sessions = sessions;
        this.users = users;
        this.jwtService = jwtService;
        this.securityLog = securityLog;
        this.clock = clock;
        this.idle = Duration.ofDays(properties.sessionIdleDays());
        this.max = Duration.ofDays(properties.sessionMaxDays());
    }

    public Duration idleLifetime() {
        return idle;
    }

    @Transactional
    public Issued start(User user, String method, ClientInfo client) {
        Instant now = clock.instant();
        String refreshToken = Keys.randomToken(REFRESH_TOKEN_BYTES);
        AuthSession session = sessions.save(new AuthSession(user.getId(), Keys.sha256Hex(refreshToken), method,
                client.ip(), client.userAgent(), now, idle, max));
        user.recordSuccessfulLogin(now);
        securityLog.record(user.getId(), SecurityLog.SIGNED_IN, method, client);
        return issue(user, session, refreshToken);
    }

    /** Swaps a refresh token for a new pair. The 401 cases still save their changes (noRollbackFor). */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public Issued refresh(String refreshToken, ClientInfo client) {
        if (refreshToken == null || refreshToken.isBlank() || refreshToken.length() > 200) {
            throw new UnauthorizedException(SESSION_ENDED);
        }
        Instant now = clock.instant();
        String hash = Keys.sha256Hex(refreshToken);
        List<AuthSession> found = sessions.findForRefresh(hash);
        if (found.isEmpty()) {
            throw new UnauthorizedException(SESSION_ENDED);
        }
        AuthSession session = found.get(0);

        if (!hash.equals(session.getTokenHash())) {
            // This token was already swapped for a newer one. Two holders means one is a thief.
            if (session.isActive(now)) {
                session.revoke(now, "TOKEN_REUSE");
                securityLog.record(session.getUserId(), SecurityLog.TOKEN_REUSE,
                        "An old sign-in token was used again, so that device was signed out.", client);
            }
            throw new UnauthorizedException(SESSION_ENDED);
        }
        if (!session.isActive(now)) {
            throw new UnauthorizedException(SESSION_ENDED);
        }
        User user = users.findByIdWithTenant(session.getUserId())
                .orElseThrow(() -> new UnauthorizedException(SESSION_ENDED));

        String next = Keys.randomToken(REFRESH_TOKEN_BYTES);
        session.rotate(Keys.sha256Hex(next), client.ip(), client.userAgent(), now, idle);
        return issue(user, session, next);
    }

    private Issued issue(User user, AuthSession session, String refreshToken) {
        String accessToken = jwtService.generateToken(
                user.getId(), user.getTenant().getId(), user.getRole(), session.getId());
        return new Issued(accessToken, jwtService.getTtlSeconds(), refreshToken, session.getId());
    }

    /** Signing out: ends the session this cookie belongs to. Unknown tokens are simply ignored. */
    @Transactional
    public void end(String refreshToken, ClientInfo client) {
        if (refreshToken == null || refreshToken.isBlank() || refreshToken.length() > 200) {
            return;
        }
        sessions.findByTokenHash(Keys.sha256Hex(refreshToken)).ifPresent(session -> {
            if (session.getRevokedAt() == null) {
                session.revoke(clock.instant(), "SIGNED_OUT");
                securityLog.record(session.getUserId(), SecurityLog.SIGNED_OUT, null, client);
            }
        });
    }

    @Transactional(readOnly = true)
    public boolean isActive(UUID sessionId) {
        return sessions.isActive(sessionId, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<AuthSession> active(UUID userId) {
        return sessions.findActive(userId, clock.instant());
    }

    @Transactional
    public void revoke(UUID userId, UUID sessionId, ClientInfo client) {
        AuthSession session = sessions.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new NotFoundException("That session does not exist."));
        session.revoke(clock.instant(), "REVOKED_BY_USER");
        securityLog.record(userId, SecurityLog.SESSION_REVOKED, "A device was signed out.", client);
    }

    /** Ends every session of this person, optionally keeping the one they are using right now. */
    @Transactional
    public int revokeAll(UUID userId, UUID keepSessionId, String reason) {
        Instant now = clock.instant();
        return keepSessionId == null
                ? sessions.revokeAll(userId, now, reason)
                : sessions.revokeAllExcept(userId, keepSessionId, now, reason);
    }
}
