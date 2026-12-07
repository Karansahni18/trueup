package com.karan.trueup.auth.google;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.karan.trueup.auth.support.AuthProperties;
import com.karan.trueup.auth.support.Keys;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Google sign-in with the OAuth 2.0 authorization-code flow and OpenID Connect.
 * The secret never leaves this server, PKCE ties the code to the browser that started the flow,
 * and the ID token is trusted only after its signature, issuer, audience, expiry and nonce all check out.
 */
@Component
public class HttpGoogleOAuthClient implements GoogleOAuthClient {

    private static final String AUTHORIZE_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final URI TOKEN_URL = URI.create("https://oauth2.googleapis.com/token");
    private static final String KEYS_URL = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TokenResponse(@JsonProperty("id_token") String idToken) {
    }

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final JsonMapper jsonMapper;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final NimbusJwtDecoder idTokenDecoder;

    public HttpGoogleOAuthClient(AuthProperties properties, JsonMapper jsonMapper) {
        this.clientId = properties.google().clientId();
        this.clientSecret = properties.google().clientSecret();
        this.redirectUri = properties.baseUrl() + "/api/auth/google/callback";
        this.jsonMapper = jsonMapper;

        // Fetches and caches Google's public keys the first time a token is checked.
        this.idTokenDecoder = NimbusJwtDecoder.withJwkSetUri(KEYS_URL).build();
        OAuth2TokenValidator<Jwt> issuer = jwt -> jwt.getClaimAsString("iss") != null
                && ISSUERS.contains(jwt.getClaimAsString("iss")) ? OAuth2TokenValidatorResult.success() : invalid("issuer");
        OAuth2TokenValidator<Jwt> audience = jwt -> jwt.getAudience() != null
                && jwt.getAudience().size() == 1 && jwt.getAudience().contains(clientId)
                ? OAuth2TokenValidatorResult.success() : invalid("audience");
        this.idTokenDecoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(), issuer, audience));
    }

    private static OAuth2TokenValidatorResult invalid(String what) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Wrong " + what, null));
    }

    @Override
    public boolean isConfigured() {
        return !clientId.isBlank() && !clientSecret.isBlank();
    }

    @Override
    public String authorizationUrl(String state, String nonce, String codeChallenge) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("client_id", clientId);
        query.put("redirect_uri", redirectUri);
        query.put("response_type", "code");
        query.put("scope", "openid email profile");
        query.put("state", state);
        query.put("nonce", nonce);
        query.put("code_challenge", codeChallenge);
        query.put("code_challenge_method", "S256");
        query.put("prompt", "select_account");
        return AUTHORIZE_URL + "?" + form(query);
    }

    @Override
    public GoogleIdentity exchange(String code, String codeVerifier, String expectedNonce) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("grant_type", "authorization_code");
        body.put("code", code);
        body.put("client_id", clientId);
        body.put("client_secret", clientSecret);
        body.put("redirect_uri", redirectUri);
        body.put("code_verifier", codeVerifier);

        String idToken;
        try {
            HttpRequest request = HttpRequest.newBuilder(TOKEN_URL)
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(form(body)))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                // Only the status: the body could echo the code or the secret.
                throw new GoogleAuthException("Google refused the code (status " + response.statusCode() + ")");
            }
            idToken = jsonMapper.readValue(response.body(), TokenResponse.class).idToken();
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof GoogleAuthException known) {
                throw known;
            }
            throw new GoogleAuthException("Google could not be reached", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new GoogleAuthException("Interrupted while talking to Google", ex);
        }
        if (idToken == null || idToken.isBlank()) {
            throw new GoogleAuthException("Google did not send an ID token");
        }

        Jwt jwt;
        try {
            jwt = idTokenDecoder.decode(idToken);
        } catch (JwtException ex) {
            throw new GoogleAuthException("Google's ID token did not pass verification", ex);
        }
        // The nonce proves this token answers the request this browser started, not a replayed one.
        if (!Keys.constantTimeEquals(expectedNonce, jwt.getClaimAsString("nonce"))) {
            throw new GoogleAuthException("Google's ID token has the wrong nonce");
        }
        if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            throw new GoogleAuthException("Google's ID token has no subject");
        }
        return new GoogleIdentity(jwt.getSubject(), jwt.getClaimAsString("email"),
                Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")), jwt.getClaimAsString("name"));
    }

    private static String form(Map<String, String> values) {
        return values.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }
}
