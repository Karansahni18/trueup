package com.karan.trueup.auth.support;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;

/**
 * Two cheap checks that run before anything else on /api.
 *
 * 1. Cross-site requests are refused. Browsers attach cookies automatically, so a page on another site
 *    could otherwise make a signed-in browser call the sign-in endpoints (CSRF). Browsers always say
 *    where a state-changing request came from (Origin, Sec-Fetch-Site); anything not from our own site
 *    is turned away. Tools like curl send neither header, and carry no cookies to abuse.
 * 2. One address cannot hammer the sign-in endpoints.
 */
public class RequestGuardFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final String ownOrigin;
    private final RateLimiter rateLimiter;
    private final int requestsPerMinute;

    public RequestGuardFilter(AuthProperties properties, RateLimiter rateLimiter) {
        this.ownOrigin = properties.origin();
        this.rateLimiter = rateLimiter;
        this.requestsPerMinute = properties.requestsPerMinutePerIp();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!SAFE_METHODS.contains(request.getMethod()) && isCrossSite(request)) {
            write(response, 403, "Forbidden", "This request did not come from the TrueUp site.");
            return;
        }
        if (request.getRequestURI().startsWith("/api/auth/")) {
            String key = "auth-ip:" + request.getRemoteAddr();
            if (!rateLimiter.tryAcquire(key, requestsPerMinute, Duration.ofMinutes(1))) {
                response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(rateLimiter.secondsLeft(key)));
                write(response, 429, "Too Many Requests", "Too many attempts. Please wait a little and try again.");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private boolean isCrossSite(HttpServletRequest request) {
        if ("cross-site".equalsIgnoreCase(request.getHeader("Sec-Fetch-Site"))) {
            return true;
        }
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null) {
            return false;
        }
        if (origin.equalsIgnoreCase(ownOrigin)) {
            return false;
        }
        // Also fine: the origin is the very host this request was addressed to (same-origin by definition).
        try {
            URI uri = URI.create(origin);
            String authority = uri.getPort() == -1 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
            return uri.getHost() == null || !authority.equalsIgnoreCase(request.getHeader(HttpHeaders.HOST));
        } catch (IllegalArgumentException ex) {
            return true;
        }
    }

    private static void write(HttpServletResponse response, int status, String title, String detail)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"title\":\"" + title + "\",\"status\":" + status
                + ",\"detail\":\"" + detail + "\"}");
    }
}
