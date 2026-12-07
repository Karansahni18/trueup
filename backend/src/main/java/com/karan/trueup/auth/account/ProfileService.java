package com.karan.trueup.auth.account;

import com.karan.trueup.auth.otp.OtpChannel;
import com.karan.trueup.auth.otp.OtpPurpose;
import com.karan.trueup.auth.otp.OtpService;
import com.karan.trueup.auth.session.AuthSession;
import com.karan.trueup.auth.session.SessionService;
import com.karan.trueup.auth.support.AuthEvent;
import com.karan.trueup.auth.support.ClientInfo;
import com.karan.trueup.auth.support.Emails;
import com.karan.trueup.auth.support.Gstin;
import com.karan.trueup.auth.support.PasswordPolicy;
import com.karan.trueup.auth.support.PhoneNumbers;
import com.karan.trueup.auth.support.RateLimiter;
import com.karan.trueup.auth.support.SecurityLog;
import com.karan.trueup.auth.support.TooManyRequestsException;
import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.common.exception.ForbiddenException;
import com.karan.trueup.common.exception.UnauthorizedException;
import com.karan.trueup.tenant.Role;
import com.karan.trueup.tenant.Tenant;
import com.karan.trueup.tenant.User;
import com.karan.trueup.tenant.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** What a signed-in person can see and change about themselves, their business and their devices. */
@Service
public class ProfileService {

    public record BusinessView(UUID id, String name, String country, String currency, String gstin) {
    }

    /** userId, tenantId and role come first because older clients read exactly those three. */
    public record MeResponse(UUID userId, UUID tenantId, Role role, String fullName, String email, String phone,
                             boolean emailVerified, boolean phoneVerified, boolean hasPassword,
                             boolean googleLinked, BusinessView business) {
    }

    public record SessionView(UUID id, String method, String ipAddress, String userAgent, Instant createdAt,
                              Instant lastUsedAt, boolean current) {
    }

    public record ActivityView(String type, String detail, String ipAddress, String userAgent, Instant at) {
    }

    private static final String ALREADY_USED = "That is already used by another account.";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessionService;
    private final OtpService otpService;
    private final PhoneNumbers phoneNumbers;
    private final RateLimiter rateLimiter;
    private final SecurityLog securityLog;
    private final Clock clock;

    public ProfileService(UserRepository users, PasswordEncoder passwordEncoder, SessionService sessionService,
                          OtpService otpService, PhoneNumbers phoneNumbers, RateLimiter rateLimiter,
                          SecurityLog securityLog, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
        this.otpService = otpService;
        this.phoneNumbers = phoneNumbers;
        this.rateLimiter = rateLimiter;
        this.securityLog = securityLog;
        this.clock = clock;
    }

    private User load(UUID userId) {
        return users.findByIdWithTenant(userId)
                .orElseThrow(() -> new UnauthorizedException("This account no longer exists."));
    }

    @Transactional(readOnly = true)
    public MeResponse me(UUID userId) {
        return view(load(userId));
    }

    private static MeResponse view(User user) {
        Tenant tenant = user.getTenant();
        String currency = Currency.getInstance(Locale.of("", tenant.getCountry())).getCurrencyCode();
        return new MeResponse(user.getId(), tenant.getId(), user.getRole(), user.getFullName(), user.getEmail(),
                user.getPhone(), user.isEmailVerified(), user.getPhoneVerifiedAt() != null, user.hasPassword(),
                user.getGoogleSubject() != null,
                new BusinessView(tenant.getId(), tenant.getName(), tenant.getCountry(), currency, tenant.getGstin()));
    }

    @Transactional
    public MeResponse updateProfile(UUID userId, String fullName) {
        User user = load(userId);
        user.setFullName(fullName.replaceAll("\\p{Cntrl}", " ").trim());
        return view(user);
    }

    @Transactional
    public MeResponse updateBusiness(UUID userId, String name, String rawGstin) {
        User user = load(userId);
        if (user.getRole() != Role.OWNER) {
            throw new ForbiddenException("Only the owner can change the business details.");
        }
        Tenant tenant = user.getTenant();
        String gstin = Gstin.normalize(rawGstin);
        if (!gstin.isEmpty()) {
            if (!"IN".equals(tenant.getCountry())) {
                throw new BadRequestException("A GSTIN only applies to businesses in India.");
            }
            if (!Gstin.isValid(gstin)) {
                throw new BadRequestException("That GSTIN is not valid. Please check each character.");
            }
        }
        tenant.rename(name.replaceAll("\\p{Cntrl}", " ").trim());
        tenant.setGstin(gstin.isEmpty() ? null : gstin);
        return view(user);
    }

    /** Changes the password (or sets a first one) and signs every other device out. */
    @Transactional(noRollbackFor = {BadRequestException.class, TooManyRequestsException.class})
    public void changePassword(UUID userId, UUID currentSessionId, String currentPassword, String newPassword,
                               ClientInfo client) {
        User user = load(userId);
        if (user.hasPassword()) {
            String key = "password-change:" + userId;
            if (rateLimiter.isBlocked(key, 5)) {
                throw new TooManyRequestsException(rateLimiter.secondsLeft(key));
            }
            if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
                rateLimiter.record(key, Duration.ofMinutes(15));
                throw new BadRequestException("Your current password is not right.");
            }
            rateLimiter.reset(key);
        }
        PasswordPolicy.check(newPassword, user.getEmail(), user.getPhone(), user.getFullName());
        user.changePassword(passwordEncoder.encode(newPassword), clock.instant());
        sessionService.revokeAll(userId, currentSessionId, "PASSWORD_CHANGED");
        securityLog.record(userId, SecurityLog.PASSWORD_CHANGED, "Other devices were signed out.", client);
    }

    /** Step one of adding a phone or email: send a code to it. */
    @Transactional
    public OtpService.Sent requestContactCode(UUID userId, OtpChannel channel, String rawDestination,
                                              String country, ClientInfo client) {
        User user = load(userId);
        String region = country != null ? country : user.getTenant().getCountry();
        String destination = channel == OtpChannel.SMS
                ? phoneNumbers.normalize(rawDestination, region)
                : Emails.normalize(rawDestination);
        boolean taken = channel == OtpChannel.SMS
                ? users.findByPhoneWithTenant(destination).filter(other -> !other.getId().equals(userId)).isPresent()
                : users.findByEmailWithTenant(destination).filter(other -> !other.getId().equals(userId)).isPresent();
        if (taken) {
            throw new ConflictException(ALREADY_USED);
        }
        return otpService.request(channel, destination, OtpPurpose.LINK, client, true);
    }

    /** Step two: the code was right, so the phone or email now belongs to this account. */
    @Transactional
    public MeResponse confirmContact(UUID userId, UUID challengeId, String code, ClientInfo client) {
        if (!rateLimiter.tryAcquire("contact-verify:" + userId, 20, Duration.ofMinutes(10))) {
            throw new TooManyRequestsException(rateLimiter.secondsLeft("contact-verify:" + userId));
        }
        OtpService.Verified verified = otpService.verify(challengeId, code, OtpPurpose.LINK)
                .orElseThrow(() -> new BadRequestException(OtpService.WRONG_CODE));
        User user = load(userId);
        Instant now = clock.instant();
        if (verified.channel() == OtpChannel.SMS) {
            user.verifyPhone(verified.destination(), now);
        } else {
            user.verifyEmail(verified.destination(), now);
        }
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(ALREADY_USED);
        }
        securityLog.record(userId, SecurityLog.CONTACT_VERIFIED,
                verified.channel() == OtpChannel.SMS ? "A phone number was confirmed." : "An email was confirmed.",
                client);
        return view(user);
    }

    @Transactional(readOnly = true)
    public List<SessionView> sessions(UUID userId, UUID currentSessionId) {
        return sessionService.active(userId).stream()
                .map(s -> view(s, currentSessionId))
                .toList();
    }

    private static SessionView view(AuthSession s, UUID currentSessionId) {
        return new SessionView(s.getId(), s.getMethod(), s.getIpAddress(), s.getUserAgent(), s.getCreatedAt(),
                s.getLastUsedAt(), s.getId().equals(currentSessionId));
    }

    @Transactional(readOnly = true)
    public List<ActivityView> activity(UUID userId) {
        return securityLog.recent(userId).stream()
                .map((AuthEvent e) -> new ActivityView(e.getType(), e.getDetail(), e.getIpAddress(),
                        e.getUserAgent(), e.getCreatedAt()))
                .toList();
    }
}
