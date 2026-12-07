package com.karan.trueup.auth.session;

import com.karan.trueup.auth.support.AuthProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * The cookies TrueUp sets. All are HttpOnly (JavaScript cannot read them, so a script injected into
 * the page cannot steal them), limited to the sign-in paths, and Secure whenever the site is on HTTPS.
 */
@Component
public class AuthCookies {

    /** The refresh token. Strict: never sent on a request that started on another site. */
    public static final String REFRESH = "trueup_rt";
    /** Proof of a verified phone, email or Google account while the person finishes signing up. */
    public static final String SIGNUP = "trueup_signup";
    /** Marks the browser that just registered with a password, until it confirms the email. */
    public static final String REGISTRATION = "trueup_reg";
    /** State for the round trip to Google. Lax, because the trip back starts on Google's site. */
    public static final String OAUTH = "trueup_oauth";

    private static final String AUTH_PATH = "/api/auth";

    private final boolean secure;

    public AuthCookies(AuthProperties properties) {
        this.secure = properties.secureCookies();
    }

    public void setRefresh(HttpServletResponse response, String token, Duration lifetime) {
        add(response, REFRESH, token, lifetime, "Strict");
    }

    public void clearRefresh(HttpServletResponse response) {
        add(response, REFRESH, "", Duration.ZERO, "Strict");
    }

    public void setSignup(HttpServletResponse response, String ticket, Duration lifetime) {
        add(response, SIGNUP, ticket, lifetime, "Strict");
    }

    public void clearSignup(HttpServletResponse response) {
        add(response, SIGNUP, "", Duration.ZERO, "Strict");
    }

    public void setRegistration(HttpServletResponse response, String ticket, Duration lifetime) {
        add(response, REGISTRATION, ticket, lifetime, "Strict");
    }

    public void clearRegistration(HttpServletResponse response) {
        add(response, REGISTRATION, "", Duration.ZERO, "Strict");
    }

    public void setOauth(HttpServletResponse response, String state, Duration lifetime) {
        add(response, OAUTH, state, lifetime, "Lax");
    }

    public void clearOauth(HttpServletResponse response) {
        add(response, OAUTH, "", Duration.ZERO, "Lax");
    }

    private void add(HttpServletResponse response, String name, String value, Duration maxAge, String sameSite) {
        ResponseCookie cookie = ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .path(AUTH_PATH)
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public static String read(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
