package com.karan.trueup.auth;

import com.karan.trueup.tenant.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Makes and checks the short-lived access token. It is signed (HS256), lives only in the web app's memory,
 * and names the session it belongs to, so signing a device out stops its token straight away.
 */
@Service
public class JwtService {

    private static final String ISSUER = "trueup";
    private static final String CLAIM_TENANT_ID = "tenantId";
    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_SESSION_ID = "sid";

    /** What a valid token says: who, and (when it came from a sign-in) which session. */
    public record ParsedToken(AuthenticatedUser user, UUID sessionId) {
    }

    private final SecretKey key;
    private final long ttlSeconds;

    public JwtService(@Value("${trueup.jwt.secret}") String secret,
                      @Value("${trueup.jwt.ttl-seconds}") long ttlSeconds) {
        // Refuses to start with a secret shorter than 256 bits.
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttlSeconds = ttlSeconds;
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    public String generateToken(UUID userId, UUID tenantId, Role role) {
        return generateToken(userId, tenantId, role, null);
    }

    public String generateToken(UUID userId, UUID tenantId, Role role, UUID sessionId) {
        Instant now = Instant.now();
        var builder = Jwts.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .claim(CLAIM_TENANT_ID, tenantId.toString())
                .claim(CLAIM_ROLE, role.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)));
        if (sessionId != null) {
            builder.claim(CLAIM_SESSION_ID, sessionId.toString());
        }
        return builder.signWith(key, Jwts.SIG.HS256).compact();
    }

    public AuthenticatedUser parse(String token) {
        return parseToken(token).user();
    }

    public ParsedToken parseToken(String token) {
        // verifyWith(SecretKey) only ever accepts HMAC signatures: "alg: none" and RSA tricks are rejected.
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(ISSUER)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String tenantId = claims.get(CLAIM_TENANT_ID, String.class);
        String role = claims.get(CLAIM_ROLE, String.class);
        String sessionId = claims.get(CLAIM_SESSION_ID, String.class);
        if (claims.getSubject() == null || tenantId == null || role == null) {
            throw new JwtException("Token is missing required claims");
        }

        try {
            AuthenticatedUser user = new AuthenticatedUser(
                    UUID.fromString(claims.getSubject()),
                    UUID.fromString(tenantId),
                    Role.valueOf(role));
            return new ParsedToken(user, sessionId == null ? null : UUID.fromString(sessionId));
        } catch (IllegalArgumentException ex) {
            throw new JwtException("Token claims are malformed", ex);
        }
    }
}
