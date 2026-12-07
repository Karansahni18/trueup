package com.karan.trueup.auth.support;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/** Every sign-in setting in one place. See application.properties for what each one means. */
@ConfigurationProperties(prefix = "trueup.auth")
public record AuthProperties(
        @DefaultValue("http://localhost:5173") String baseUrl,
        @DefaultValue("") String cookieSecure,
        @DefaultValue("IN") String defaultCountry,
        @DefaultValue("true") boolean requireVerifiedEmail,
        @DefaultValue("false") boolean devEchoCodes,
        @DefaultValue("14") int sessionIdleDays,
        @DefaultValue("60") int sessionMaxDays,
        @DefaultValue("5") int maxFailedLogins,
        @DefaultValue("15") int lockMinutes,
        @DefaultValue("600") int otpTtlSeconds,
        @DefaultValue("30") int otpResendSeconds,
        @DefaultValue("5") int otpMaxAttempts,
        @DefaultValue("5") int otpMaxPerHour,
        @DefaultValue("30") int otpMaxPerHourPerIp,
        @DefaultValue("240") int requestsPerMinutePerIp,
        @DefaultValue({"IN", "US", "CA", "GB", "AE", "SG", "AU", "NZ", "DE", "FR", "NL", "IE", "ES", "IT", "SE", "CH", "SA", "QA",
                "KW", "OM", "BH", "MY", "ID", "PH", "TH", "JP", "KR", "HK", "ZA", "NG", "KE", "BR", "MX", "LK", "NP", "BD"})
        List<String> allowedRegions,
        Google google) {

    public record Google(@DefaultValue("") String clientId, @DefaultValue("") String clientSecret) {

        public boolean isConfigured() {
            return !clientId.isBlank() && !clientSecret.isBlank();
        }
    }

    public AuthProperties {
        baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        defaultCountry = defaultCountry.toUpperCase(Locale.ROOT);
        allowedRegions = allowedRegions.stream().map(r -> r.trim().toUpperCase(Locale.ROOT)).toList();
        if (google == null) {
            google = new Google("", "");
        }
    }

    /** Cookies are marked Secure when the site is served over HTTPS, unless set explicitly. */
    public boolean secureCookies() {
        if (!cookieSecure.isBlank()) {
            return Boolean.parseBoolean(cookieSecure);
        }
        return baseUrl.startsWith("https://");
    }

    /** The site's own origin, for example https://app.example.in. Requests from anywhere else are refused. */
    public String origin() {
        URI uri = URI.create(baseUrl);
        String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
        return uri.getScheme() + "://" + uri.getHost() + port;
    }

    public String host() {
        return URI.create(baseUrl).getHost();
    }

    /** Handy defaults for unit tests. */
    public static AuthProperties defaults() {
        return new AuthProperties("http://localhost:5173", "", "IN", true, false, 14, 60, 5, 15, 600, 30, 5, 5, 30, 240,
                List.of("IN", "US", "GB", "AE", "SG"), new Google("", ""));
    }
}
