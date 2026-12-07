package com.karan.trueup.auth;

import com.karan.trueup.auth.dto.AuthRequests.CompleteSignup;
import com.karan.trueup.auth.dto.LoginRequest;
import com.karan.trueup.auth.dto.RegisterRequest;
import com.karan.trueup.auth.dto.RegisterResponse;
import com.karan.trueup.auth.google.GoogleIdentity;
import com.karan.trueup.auth.otp.OtpChannel;
import com.karan.trueup.auth.otp.OtpPurpose;
import com.karan.trueup.auth.otp.OtpService;
import com.karan.trueup.auth.session.SessionService;
import com.karan.trueup.auth.support.AuthProperties;
import com.karan.trueup.auth.support.ClientInfo;
import com.karan.trueup.auth.support.Countries;
import com.karan.trueup.auth.support.Emails;
import com.karan.trueup.auth.support.Gstin;
import com.karan.trueup.auth.support.PasswordPolicy;
import com.karan.trueup.auth.support.PhoneNumbers;
import com.karan.trueup.auth.support.RateLimiter;
import com.karan.trueup.auth.support.SecurityLog;
import com.karan.trueup.auth.support.TokenSealer;
import com.karan.trueup.auth.support.TooManyRequestsException;
import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.common.exception.ForbiddenException;
import com.karan.trueup.common.exception.UnauthorizedException;
import com.karan.trueup.ledger.ChartOfAccountsService;
import com.karan.trueup.tenant.Role;
import com.karan.trueup.tenant.Tenant;
import com.karan.trueup.tenant.TenantRepository;
import com.karan.trueup.tenant.User;
import com.karan.trueup.tenant.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Every way of getting in: password, a code by SMS or email, Google, and finishing a new sign-up. */
@Service
public class AuthService {

    public static final String EMAIL_NOT_VERIFIED = "EMAIL_NOT_VERIFIED";
    public static final Duration SIGNUP_TICKET_LIFETIME = Duration.ofMinutes(20);
    public static final Duration REGISTRATION_TICKET_LIFETIME = Duration.ofMinutes(30);

    private static final String REGISTRATION_PURPOSE = "registration";

    /** Sealed into a cookie for the browser that registered an email with a password. */
    public record RegistrationTicket(String email) {
    }

    private static final String EMAIL_TAKEN = "An account with this email already exists.";
    private static final String ALREADY_REGISTERED = "An account already exists for this. Please sign in instead.";
    private static final String BAD_CREDENTIALS = "Invalid email or password.";
    private static final String SIGNUP_EXPIRED = "Your sign-up took too long. Please start again.";

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ChartOfAccountsService chartOfAccountsService;
    private final SessionService sessionService;
    private final OtpService otpService;
    private final Countries countries;
    private final PhoneNumbers phoneNumbers;
    private final RateLimiter rateLimiter;
    private final SecurityLog securityLog;
    private final TokenSealer tokenSealer;
    private final AuthProperties properties;
    private final Clock clock;
    private final String dummyHash;

    public AuthService(TenantRepository tenantRepository,
                       UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       ChartOfAccountsService chartOfAccountsService,
                       SessionService sessionService,
                       OtpService otpService,
                       Countries countries,
                       PhoneNumbers phoneNumbers,
                       RateLimiter rateLimiter,
                       SecurityLog securityLog,
                       TokenSealer tokenSealer,
                       AuthProperties properties,
                       Clock clock) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.chartOfAccountsService = chartOfAccountsService;
        this.sessionService = sessionService;
        this.otpService = otpService;
        this.countries = countries;
        this.phoneNumbers = phoneNumbers;
        this.rateLimiter = rateLimiter;
        this.securityLog = securityLog;
        this.tokenSealer = tokenSealer;
        this.properties = properties;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    // ---------------------------------------------------------------- email and password

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        String email = request.email().trim().toLowerCase(java.util.Locale.ROOT);
        PasswordPolicy.check(request.password(), email, request.fullName());
        Countries.Country country = countries.resolve(request.country());

        if (userRepository.emailExists(email)) {
            throw new ConflictException(EMAIL_TAKEN);
        }

        Tenant tenant = tenantRepository.save(new Tenant(request.businessName().trim(), country.code()));
        chartOfAccountsService.createDefaultAccounts(tenant.getId(), country.currency());
        User owner = new User(tenant, email, passwordEncoder.encode(request.password()), Role.OWNER);
        owner.setFullName(clean(request.fullName()));

        try {
            userRepository.saveAndFlush(owner);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(EMAIL_TAKEN);
        }
        securityLog.record(owner.getId(), SecurityLog.SIGNED_UP, "PASSWORD", ClientInfo.unknown());

        return new RegisterResponse(tenant.getId(), owner.getId(), owner.getEmail());
    }

    /**
     * Given to the browser that just registered. Confirming the email from that same browser keeps the
     * password; confirming it from anywhere else throws the password away (see verifyCode).
     */
    public String registrationTicket(String email) {
        return tokenSealer.seal(REGISTRATION_PURPOSE,
                new RegistrationTicket(email.trim().toLowerCase(java.util.Locale.ROOT)), REGISTRATION_TICKET_LIFETIME);
    }

    /** Failed attempts must be saved even though the request ends in an error, hence noRollbackFor. */
    @Transactional(noRollbackFor = {UnauthorizedException.class, TooManyRequestsException.class,
            ForbiddenException.class})
    public SessionService.Issued login(LoginRequest request, ClientInfo client) {
        String email = request.email().trim().toLowerCase(java.util.Locale.ROOT);
        Duration lockFor = Duration.ofMinutes(properties.lockMinutes());
        // Counted per email whether or not the account exists, so the answer never reveals which it is.
        String failuresKey = "login-fail:" + email;
        if (rateLimiter.isBlocked(failuresKey, properties.maxFailedLogins())) {
            throw new TooManyRequestsException(rateLimiter.secondsLeft(failuresKey));
        }

        Optional<User> found = userRepository.findByEmailWithTenant(email);

        // Always run one BCrypt comparison so response time does not reveal whether the email exists.
        String hashToCheck = found.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);

        Instant now = clock.instant();
        if (found.isPresent() && found.get().isLocked(now)) {
            throw new TooManyRequestsException(
                    Math.max(1, Duration.between(now, found.get().getLockedUntil()).getSeconds()));
        }
        if (found.isEmpty() || !found.get().hasPassword() || !passwordMatches) {
            rateLimiter.record(failuresKey, lockFor);
            found.ifPresent(user -> {
                boolean locked = user.recordFailedLogin(now, properties.maxFailedLogins(), lockFor);
                securityLog.record(user.getId(), locked ? SecurityLog.ACCOUNT_LOCKED : SecurityLog.SIGN_IN_FAILED,
                        locked ? "Too many wrong passwords. Locked for " + properties.lockMinutes() + " minutes."
                                : "Wrong password.", client);
            });
            throw new UnauthorizedException(BAD_CREDENTIALS);
        }

        User user = found.get();
        if (properties.requireVerifiedEmail() && !user.isEmailVerified()) {
            throw new ForbiddenException(EMAIL_NOT_VERIFIED,
                    "Please confirm your email first. We'll send you a code.");
        }
        rateLimiter.reset(failuresKey);
        if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
            user.upgradePasswordHash(passwordEncoder.encode(request.password()));
        }
        return sessionService.start(user, SessionService.METHOD_PASSWORD, client);
    }

    // ---------------------------------------------------------------- one-time codes

    /** Sends a code to sign in (or sign up) with, or to reset a forgotten password. */
    @Transactional
    public OtpService.Sent requestCode(OtpChannel channel, String rawDestination, String country,
                                       OtpPurpose purpose, ClientInfo client) {
        if (purpose == OtpPurpose.RESET) {
            if (channel != OtpChannel.EMAIL) {
                throw new BadRequestException("Passwords are reset by email.");
            }
            String email = Emails.normalize(rawDestination);
            // Same answer either way; the email only goes out if there is an account to reset.
            return otpService.request(channel, email, purpose, client, userRepository.emailExists(email));
        }
        String destination = channel == OtpChannel.SMS
                ? phoneNumbers.normalize(rawDestination, country)
                : Emails.normalize(rawDestination);
        return otpService.request(channel, destination, OtpPurpose.LOGIN, client, true);
    }

    /** The code was typed in. Signs an existing person in, or hands a new one a sign-up ticket. */
    @Transactional
    public SignInOutcome verifyCode(UUID challengeId, String code, String registrationTicket, ClientInfo client) {
        OtpService.Verified verified = checkCode(challengeId, code, OtpPurpose.LOGIN, client);
        Instant now = clock.instant();

        if (verified.channel() == OtpChannel.SMS) {
            Optional<User> user = userRepository.findByPhoneWithTenant(verified.destination());
            if (user.isEmpty()) {
                return ticket(new SignupTicket(SignupTicket.PHONE, null, verified.destination(), null, null));
            }
            user.get().verifyPhone(verified.destination(), now);
            return SignInOutcome.signedIn(sessionService.start(user.get(), SessionService.METHOD_PHONE_CODE, client));
        }

        Optional<User> found = userRepository.findByEmailWithTenant(verified.destination());
        if (found.isEmpty()) {
            return ticket(new SignupTicket(SignupTicket.EMAIL, verified.destination(), null, null, null));
        }
        User user = found.get();
        if (!user.isEmailVerified() && user.hasPassword() && !registeredInThisBrowser(registrationTicket, user)) {
            // Anyone can register any email with a password of their choosing. Until now nobody had
            // proved they own this one. The person holding the code does; whoever typed that password
            // may be someone else, so it must never start working.
            user.clearPassword();
            sessionService.revokeAll(user.getId(), null, "EMAIL_CLAIMED");
            securityLog.record(user.getId(), SecurityLog.PASSWORD_REMOVED,
                    "An unconfirmed password was removed when the email was confirmed from another browser.", client);
        }
        user.verifyEmail(verified.destination(), now);
        return SignInOutcome.signedIn(sessionService.start(user, SessionService.METHOD_EMAIL_CODE, client));
    }

    private boolean registeredInThisBrowser(String registrationTicket, User user) {
        return tokenSealer.open(REGISTRATION_PURPOSE, registrationTicket, RegistrationTicket.class)
                .map(ticket -> ticket.email().equals(user.getEmail()))
                .orElse(false);
    }

    /** Forgot password: the emailed code proves who they are, then the new password is set and they are in. */
    @Transactional
    public SessionService.Issued resetPassword(UUID challengeId, String code, String newPassword,
                                               ClientInfo client) {
        PasswordPolicy.check(newPassword);
        OtpService.Verified verified = checkCode(challengeId, code, OtpPurpose.RESET, client);
        User user = userRepository.findByEmailWithTenant(verified.destination())
                .orElseThrow(() -> new BadRequestException(OtpService.WRONG_CODE));
        PasswordPolicy.check(newPassword, user.getEmail(), user.getPhone(), user.getFullName());

        Instant now = clock.instant();
        user.changePassword(passwordEncoder.encode(newPassword), now);
        user.verifyEmail(verified.destination(), now);
        // Whoever had the old password, on whatever device, is out.
        sessionService.revokeAll(user.getId(), null, "PASSWORD_RESET");
        rateLimiter.reset("login-fail:" + user.getEmail());
        securityLog.record(user.getId(), SecurityLog.PASSWORD_RESET, "Every device was signed out.", client);
        return sessionService.start(user, SessionService.METHOD_EMAIL_CODE, client);
    }

    private OtpService.Verified checkCode(UUID challengeId, String code, OtpPurpose purpose, ClientInfo client) {
        if (client.ip() != null) {
            rateLimiter.check("otp-verify-ip:" + client.ip(), Math.max(40, properties.otpMaxPerHourPerIp()), Duration.ofMinutes(10));
        }
        return otpService.verify(challengeId, code, purpose)
                .orElseThrow(() -> new BadRequestException(OtpService.WRONG_CODE));
    }

    // ---------------------------------------------------------------- Google

    /** Called only after Google's signed ID token has been fully checked. */
    @Transactional
    public SignInOutcome signInWithGoogle(GoogleIdentity google, ClientInfo client) {
        Optional<User> known = userRepository.findByGoogleSubjectWithTenant(google.subject());
        if (known.isPresent()) {
            return SignInOutcome.signedIn(sessionService.start(known.get(), SessionService.METHOD_GOOGLE, client));
        }
        if (google.email() == null || !google.emailVerified()) {
            throw new BadRequestException("Your Google account's email is not verified, so we can't use it.");
        }
        String email = Emails.normalize(google.email());
        Instant now = clock.instant();

        Optional<User> byEmail = userRepository.findByEmailWithTenant(email);
        if (byEmail.isPresent()) {
            User user = byEmail.get();
            if (!user.isEmailVerified() && user.hasPassword()) {
                // Somebody registered this email with a password but never proved it was theirs.
                // It might not have been the real owner, so that password must stop working now.
                user.clearPassword();
                sessionService.revokeAll(user.getId(), null, "GOOGLE_LINKED");
            }
            user.linkGoogle(google.subject());
            user.verifyEmail(email, now);
            if (user.getFullName() == null) {
                user.setFullName(clean(google.name()));
            }
            securityLog.record(user.getId(), SecurityLog.GOOGLE_LINKED, "Google sign-in was added.", client);
            return SignInOutcome.signedIn(sessionService.start(user, SessionService.METHOD_GOOGLE, client));
        }
        return ticket(new SignupTicket(SignupTicket.GOOGLE, email, null, google.subject(), clean(google.name())));
    }

    // ---------------------------------------------------------------- finishing a sign-up

    private SignInOutcome ticket(SignupTicket ticket) {
        return SignInOutcome.needsSignup(
                tokenSealer.seal(SignupTicket.PURPOSE, ticket, SIGNUP_TICKET_LIFETIME), ticket);
    }

    public Optional<SignupTicket> readTicket(String sealedTicket) {
        return tokenSealer.open(SignupTicket.PURPOSE, sealedTicket, SignupTicket.class);
    }

    /** A new person has verified who they are and now names their business. Creates everything and signs in. */
    @Transactional
    public SessionService.Issued completeSignup(String sealedTicket, CompleteSignup request, ClientInfo client) {
        SignupTicket ticket = readTicket(sealedTicket).orElseThrow(() -> new UnauthorizedException(SIGNUP_EXPIRED));
        Countries.Country country = countries.resolve(request.country());
        String gstin = Gstin.normalize(request.gstin());
        if (!gstin.isEmpty()) {
            if (!country.code().equals("IN")) {
                throw new BadRequestException("A GSTIN only applies to businesses in India.");
            }
            if (!Gstin.isValid(gstin)) {
                throw new BadRequestException("That GSTIN is not valid. Please check each character.");
            }
        }
        if ((ticket.email() != null && userRepository.emailExists(ticket.email()))
                || (ticket.phone() != null && userRepository.phoneExists(ticket.phone()))
                || (ticket.googleSubject() != null
                        && userRepository.findByGoogleSubjectWithTenant(ticket.googleSubject()).isPresent())) {
            throw new ConflictException(ALREADY_REGISTERED);
        }

        Instant now = clock.instant();
        Tenant tenant = new Tenant(request.businessName().trim(), country.code());
        tenant.setGstin(gstin.isEmpty() ? null : gstin);
        tenant = tenantRepository.save(tenant);
        chartOfAccountsService.createDefaultAccounts(tenant.getId(), country.currency());

        User owner = User.withoutPassword(tenant, Role.OWNER);
        String name = clean(request.fullName());
        owner.setFullName(name != null ? name : ticket.fullName());
        String method;
        switch (ticket.method()) {
            case SignupTicket.PHONE -> {
                owner.verifyPhone(ticket.phone(), now);
                method = SessionService.METHOD_PHONE_CODE;
            }
            case SignupTicket.EMAIL -> {
                owner.verifyEmail(ticket.email(), now);
                method = SessionService.METHOD_EMAIL_CODE;
            }
            case SignupTicket.GOOGLE -> {
                owner.verifyEmail(ticket.email(), now);
                owner.linkGoogle(ticket.googleSubject());
                method = SessionService.METHOD_GOOGLE;
            }
            default -> throw new UnauthorizedException(SIGNUP_EXPIRED);
        }
        try {
            userRepository.saveAndFlush(owner);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ALREADY_REGISTERED);
        }
        securityLog.record(owner.getId(), SecurityLog.SIGNED_UP, method, client);
        return sessionService.start(owner, method, client);
    }

    private static String clean(String text) {
        if (text == null) {
            return null;
        }
        String cleaned = text.replaceAll("\\p{Cntrl}", " ").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > 120 ? cleaned.substring(0, 120) : cleaned;
    }
}
