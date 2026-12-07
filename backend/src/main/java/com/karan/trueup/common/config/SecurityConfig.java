package com.karan.trueup.common.config;

import com.karan.trueup.auth.JwtAuthFilter;
import com.karan.trueup.auth.JwtService;
import com.karan.trueup.auth.RestAuthenticationEntryPoint;
import com.karan.trueup.auth.session.SessionService;
import com.karan.trueup.auth.support.AuthProperties;
import com.karan.trueup.auth.support.RateLimiter;
import com.karan.trueup.auth.support.RequestGuardFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

@Configuration
public class SecurityConfig {

    /** Each step up doubles the work of guessing a password from a stolen hash. 12 is about a quarter second. */
    private static final int BCRYPT_COST = 12;

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            JwtService jwtService,
                                            SessionService sessionService,
                                            AuthProperties authProperties,
                                            RateLimiter rateLimiter,
                                            RestAuthenticationEntryPoint entryPoint) throws Exception {
        http
            // No CSRF tokens: the API is called with a bearer token that a browser never sends by itself.
            // The few cookie-based sign-in endpoints are covered by SameSite cookies and RequestGuardFilter.
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(headers -> headers
                // This server only returns JSON, so nothing may be loaded, framed or run from its answers.
                .contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"))
                .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31_536_000))
                .permissionsPolicyHeader(permissions -> permissions.policy(
                        "camera=(), microphone=(), geolocation=(), payment=()")))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health/**").permitAll()
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers("/webhooks/**").permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(entryPoint)
                .accessDeniedHandler((request, response, denied) -> {
                    response.setStatus(403);
                    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                    response.getWriter().write(
                            "{\"title\":\"Forbidden\",\"status\":403,\"detail\":\"You may not do this.\"}");
                }))
            .addFilterBefore(new JwtAuthFilter(jwtService, sessionService::isActive),
                    UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(new RequestGuardFilter(authProperties, rateLimiter), JwtAuthFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(BCRYPT_COST);
    }

    @Bean
    UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Password login is handled by AuthService");
        };
    }
}
