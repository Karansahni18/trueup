package com.karan.trueup.auth;

import com.karan.trueup.auth.dto.AuthRequests.CodeRequest;
import com.karan.trueup.auth.dto.AuthRequests.CodeVerification;
import com.karan.trueup.auth.dto.AuthRequests.CompleteSignup;
import com.karan.trueup.auth.dto.AuthRequests.PasswordReset;
import com.karan.trueup.auth.dto.AuthResult;
import com.karan.trueup.auth.dto.LoginRequest;
import com.karan.trueup.auth.dto.LoginResponse;
import com.karan.trueup.auth.dto.RegisterRequest;
import com.karan.trueup.auth.dto.RegisterResponse;
import com.karan.trueup.auth.google.GoogleOAuthClient;
import com.karan.trueup.auth.otp.OtpChannel;
import com.karan.trueup.auth.otp.OtpPurpose;
import com.karan.trueup.auth.otp.OtpService;
import com.karan.trueup.auth.session.AuthCookies;
import com.karan.trueup.auth.session.SessionService;
import com.karan.trueup.auth.support.AuthProperties;
import com.karan.trueup.auth.support.ClientInfo;
import com.karan.trueup.auth.support.Countries;
import com.karan.trueup.auth.support.PasswordPolicy;
import com.karan.trueup.auth.support.PhoneNumbers;
import com.karan.trueup.common.exception.ForbiddenException;
import com.karan.trueup.common.exception.NotFoundException;
import com.karan.trueup.common.exception.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /** What the sign-in page needs to draw itself. Nothing here is secret. */
    public record AuthConfigResponse(boolean google, boolean developmentCodes, String defaultCountry,
                                     int passwordMinLength, int codeLength, List<Countries.Country> countries) {
    }

    private final AuthService authService;
    private final SessionService sessionService;
    private final OtpService otpService;
    private final GoogleOAuthClient google;
    private final AuthCookies cookies;
    private final Countries countries;
    private final AuthProperties properties;

    public AuthController(AuthService authService, SessionService sessionService, OtpService otpService,
                          GoogleOAuthClient google, AuthCookies cookies, Countries countries,
                          AuthProperties properties) {
        this.authService = authService;
        this.sessionService = sessionService;
        this.otpService = otpService;
        this.google = google;
        this.cookies = cookies;
        this.countries = countries;
        this.properties = properties;
    }

    @GetMapping("/config")
    public AuthConfigResponse config() {
        boolean developmentCodes = properties.devEchoCodes()
                && (!otpService.isDelivered(OtpChannel.SMS) || !otpService.isDelivered(OtpChannel.EMAIL));
        return new AuthConfigResponse(google.isConfigured(), developmentCodes, countries.defaultCountry(),
                PasswordPolicy.MIN_LENGTH, OtpService.CODE_DIGITS, countries.all());
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request,
                                                     HttpServletResponse http) {
        RegisterResponse response = authService.register(request);
        cookies.setRegistration(http, authService.registrationTicket(response.email()),
                AuthService.REGISTRATION_TICKET_LIFETIME);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request,
                               HttpServletRequest http, HttpServletResponse response) {
        try {
            return signedIn(authService.login(request, ClientInfo.from(http)), response);
        } catch (ForbiddenException ex) {
            if (AuthService.EMAIL_NOT_VERIFIED.equals(ex.getCode())) {
                // The password was right; only the email is unconfirmed. Remember this browser,
                // so that confirming the email from here keeps the password it just proved it knows.
                cookies.setRegistration(response, authService.registrationTicket(request.email()),
                        AuthService.REGISTRATION_TICKET_LIFETIME);
            }
            throw ex;
        }
    }

    @PostMapping("/code/request")
    public OtpService.Sent requestCode(@Valid @RequestBody CodeRequest request, HttpServletRequest http) {
        OtpChannel channel = OtpChannel.valueOf(request.channel().toUpperCase(Locale.ROOT));
        OtpPurpose purpose = request.purpose() == null
                ? OtpPurpose.LOGIN : OtpPurpose.valueOf(request.purpose().toUpperCase(Locale.ROOT));
        return authService.requestCode(channel, request.destination(), request.country(), purpose,
                ClientInfo.from(http));
    }

    @PostMapping("/code/verify")
    public AuthResult verifyCode(@Valid @RequestBody CodeVerification request,
                                 HttpServletRequest http, HttpServletResponse response) {
        SignInOutcome outcome = authService.verifyCode(request.challengeId(), request.code(),
                AuthCookies.read(http, AuthCookies.REGISTRATION), ClientInfo.from(http));
        cookies.clearRegistration(response);
        if (outcome.isSignedIn()) {
            return authenticated(outcome.session(), response);
        }
        cookies.setSignup(response, outcome.signupTicket(), AuthService.SIGNUP_TICKET_LIFETIME);
        return AuthResult.signupRequired(pending(outcome.pending()));
    }

    @PostMapping("/password/reset")
    public AuthResult resetPassword(@Valid @RequestBody PasswordReset request,
                                    HttpServletRequest http, HttpServletResponse response) {
        return authenticated(authService.resetPassword(request.challengeId(), request.code(),
                request.newPassword(), ClientInfo.from(http)), response);
    }

    /** Who is half-way through signing up in this browser, if anyone. */
    @GetMapping("/signup")
    public AuthResult.PendingSignup pendingSignup(HttpServletRequest http) {
        return authService.readTicket(AuthCookies.read(http, AuthCookies.SIGNUP))
                .map(AuthController::pending)
                .orElseThrow(() -> new NotFoundException("There is no sign-up in progress."));
    }

    @PostMapping("/signup")
    public ResponseEntity<AuthResult> completeSignup(@Valid @RequestBody CompleteSignup request,
                                                     HttpServletRequest http, HttpServletResponse response) {
        SessionService.Issued session = authService.completeSignup(
                AuthCookies.read(http, AuthCookies.SIGNUP), request, ClientInfo.from(http));
        cookies.clearSignup(response);
        return ResponseEntity.status(HttpStatus.CREATED).body(authenticated(session, response));
    }

    /** Swaps the refresh cookie for a new one and a fresh access token. The page calls this on load. */
    @PostMapping("/refresh")
    public LoginResponse refresh(HttpServletRequest http, HttpServletResponse response) {
        try {
            return signedIn(sessionService.refresh(
                    AuthCookies.read(http, AuthCookies.REFRESH), ClientInfo.from(http)), response);
        } catch (UnauthorizedException ex) {
            cookies.clearRefresh(response);
            throw ex;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest http, HttpServletResponse response) {
        sessionService.end(AuthCookies.read(http, AuthCookies.REFRESH), ClientInfo.from(http));
        cookies.clearRefresh(response);
        cookies.clearSignup(response);
        return ResponseEntity.noContent().build();
    }

    private LoginResponse signedIn(SessionService.Issued session, HttpServletResponse response) {
        cookies.setRefresh(response, session.refreshToken(), sessionService.idleLifetime());
        return new LoginResponse(session.accessToken(), "Bearer", session.expiresInSeconds());
    }

    private AuthResult authenticated(SessionService.Issued session, HttpServletResponse response) {
        cookies.setRefresh(response, session.refreshToken(), sessionService.idleLifetime());
        return AuthResult.authenticated(session.accessToken(), session.expiresInSeconds());
    }

    private static AuthResult.PendingSignup pending(SignupTicket ticket) {
        return new AuthResult.PendingSignup(ticket.method(),
                ticket.email() == null ? null : PhoneNumbers.maskEmail(ticket.email()),
                ticket.phone() == null ? null : PhoneNumbers.mask(ticket.phone()),
                ticket.fullName());
    }
}
