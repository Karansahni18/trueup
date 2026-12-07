package com.karan.trueup.auth.google;

import com.karan.trueup.auth.AuthService;
import com.karan.trueup.auth.SignInOutcome;
import com.karan.trueup.auth.session.AuthCookies;
import com.karan.trueup.auth.session.SessionService;
import com.karan.trueup.auth.support.AuthProperties;
import com.karan.trueup.auth.support.ClientInfo;
import com.karan.trueup.auth.support.Keys;
import com.karan.trueup.auth.support.TokenSealer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/**
 * "Continue with Google". The browser is sent to Google and comes back with a one-time code.
 * Every redirect from here goes to a fixed page of our own site: nothing in the request can choose
 * the destination, so this can't be used to bounce people to another site.
 */
@RestController
@RequestMapping("/api/auth/google")
public class GoogleAuthController {

    private static final Logger log = LoggerFactory.getLogger(GoogleAuthController.class);
    private static final String STATE_PURPOSE = "oauth-google";
    private static final Duration ROUND_TRIP = Duration.ofMinutes(10);

    /** Kept in an encrypted cookie while the person is at Google. */
    record OAuthState(String state, String nonce, String verifier) {
    }

    private final GoogleOAuthClient google;
    private final AuthService authService;
    private final SessionService sessionService;
    private final AuthCookies cookies;
    private final TokenSealer sealer;
    private final String baseUrl;

    public GoogleAuthController(GoogleOAuthClient google, AuthService authService, SessionService sessionService,
                                AuthCookies cookies, TokenSealer sealer, AuthProperties properties) {
        this.google = google;
        this.authService = authService;
        this.sessionService = sessionService;
        this.cookies = cookies;
        this.sealer = sealer;
        this.baseUrl = properties.baseUrl();
    }

    @GetMapping("/start")
    public ResponseEntity<Void> start(HttpServletResponse response) {
        if (!google.isConfigured()) {
            return redirect("/sign-in?error=google_unavailable");
        }
        OAuthState state = new OAuthState(Keys.randomToken(24), Keys.randomToken(24), Keys.randomToken(48));
        cookies.setOauth(response, sealer.seal(STATE_PURPOSE, state, ROUND_TRIP), ROUND_TRIP);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION,
                        google.authorizationUrl(state.state(), state.nonce(), s256(state.verifier())))
                .build();
    }

    @GetMapping("/callback")
    public ResponseEntity<Void> callback(@RequestParam(name = "code", required = false) String code,
                                         @RequestParam(name = "state", required = false) String state,
                                         @RequestParam(name = "error", required = false) String error,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        Optional<OAuthState> saved = sealer.open(
                STATE_PURPOSE, AuthCookies.read(request, AuthCookies.OAUTH), OAuthState.class);
        cookies.clearOauth(response);

        if (!google.isConfigured() || error != null) {
            return redirect("/sign-in?error=" + ("access_denied".equals(error) ? "google_cancelled" : "google_failed"));
        }
        // The state must match the one this same browser was given, or the answer belongs to someone else.
        if (code == null || code.length() > 2048 || saved.isEmpty()
                || !Keys.constantTimeEquals(saved.get().state(), state)) {
            return redirect("/sign-in?error=google_failed");
        }

        try {
            GoogleIdentity identity = google.exchange(code, saved.get().verifier(), saved.get().nonce());
            SignInOutcome outcome = authService.signInWithGoogle(identity, ClientInfo.from(request));
            if (outcome.isSignedIn()) {
                cookies.setRefresh(response, outcome.session().refreshToken(), sessionService.idleLifetime());
                return redirect("/app");
            }
            cookies.setSignup(response, outcome.signupTicket(), AuthService.SIGNUP_TICKET_LIFETIME);
            return redirect("/welcome");
        } catch (RuntimeException ex) {
            log.warn("Google sign-in failed: {}", ex.getMessage());
            return redirect("/sign-in?error=google_failed");
        }
    }

    private ResponseEntity<Void> redirect(String path) {
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, baseUrl + path).build();
    }

    /** PKCE: Google gets only this hash now, and the original later, proving both came from us. */
    public static String s256(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
