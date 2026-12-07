package com.karan.trueup.auth.session;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * One signed-in device. The browser holds a long random refresh token in a cookie it cannot read from
 * JavaScript; this row holds only the SHA-256 of it, so a copy of the database cannot be used to sign in.
 */
@Entity
@Table(name = "auth_sessions")
public class AuthSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    /** The token that was just replaced. Seeing it again means somebody is using a stolen copy. */
    @Column(name = "previous_token_hash", length = 64)
    private String previousTokenHash;

    @Column(nullable = false, updatable = false, length = 20)
    private String method;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", length = 300)
    private String userAgent;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_used_at", nullable = false)
    private Instant lastUsedAt;

    /** Moves forward each time the session is used; a device left idle this long is signed out. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Never moves: however active, a session ends here and the person signs in again. */
    @Column(name = "absolute_expires_at", nullable = false, updatable = false)
    private Instant absoluteExpiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_reason", length = 30)
    private String revokedReason;

    protected AuthSession() {
        // required by JPA
    }

    public AuthSession(UUID userId, String tokenHash, String method, String ipAddress, String userAgent,
                       Instant now, Duration idle, Duration max) {
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.method = method;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
        this.createdAt = now;
        this.lastUsedAt = now;
        this.absoluteExpiresAt = now.plus(max);
        this.expiresAt = earlier(now.plus(idle), absoluteExpiresAt);
    }

    private static Instant earlier(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    public boolean isActive(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }

    /** Swaps in a new token and remembers the old one so that its reuse can be noticed. */
    public void rotate(String newTokenHash, String ipAddress, String userAgent, Instant now, Duration idle) {
        this.previousTokenHash = this.tokenHash;
        this.tokenHash = newTokenHash;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
        this.lastUsedAt = now;
        this.expiresAt = earlier(now.plus(idle), absoluteExpiresAt);
    }

    public void revoke(Instant now, String reason) {
        if (revokedAt == null) {
            revokedAt = now;
            revokedReason = reason;
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public String getPreviousTokenHash() {
        return previousTokenHash;
    }

    public String getMethod() {
        return method;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevokedReason() {
        return revokedReason;
    }
}
