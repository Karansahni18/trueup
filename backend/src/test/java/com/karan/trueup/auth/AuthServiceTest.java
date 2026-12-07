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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    private static final String SECRET = "unit-test-secret-0123456789abcdef0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
    private static final ClientInfo CLIENT = new ClientInfo("203.0.113.9", "JUnit");

    @Mock
    TenantRepository tenantRepository;

    @Mock
    UserRepository userRepository;

    @Mock
    PasswordEncoder passwordEncoder;

    @Mock
    ChartOfAccountsService chartOfAccountsService;

    @Mock
    SessionService sessionService;

    @Mock
    OtpService otpService;

    @Mock
    SecurityLog securityLog;

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final AuthProperties properties = AuthProperties.defaults();
    private final Countries countries = new Countries(properties);
    private final RateLimiter rateLimiter = new RateLimiter(clock);
    private final TokenSealer sealer = new TokenSealer(SECRET, JsonMapper.builder().build(), clock);
    private final SessionService.Issued issued =
            new SessionService.Issued("signed-token", 900, "refresh-token", UUID.randomUUID());

    AuthService authService;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(any())).thenReturn("hashed-value");
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sessionService.start(any(), any(), any())).thenReturn(issued);
        authService = new AuthService(tenantRepository, userRepository, passwordEncoder, chartOfAccountsService,
                sessionService, otpService, countries, new PhoneNumbers(countries), rateLimiter, securityLog,
                sealer, properties, clock);
    }

    private User verifiedUser() {
        User user = new User(new Tenant("Acme", "IN"), "owner@acme.test", "stored-hash", Role.OWNER);
        user.verifyEmail("owner@acme.test", NOW);
        return user;
    }

    // ------------------------------------------------------------ register

    @Test
    void register_createsTenantAndOwnerWithHashedPassword_inTheDefaultCountry() {
        when(userRepository.emailExists("owner@acme.test")).thenReturn(false);

        RegisterResponse response = authService.register(
                new RegisterRequest("  Acme Store ", "Owner@Acme.Test ", "Str0ngPass!"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        verify(chartOfAccountsService).createDefaultAccounts(any(), eq("INR"));
        User saved = captor.getValue();

        assertThat(saved.getEmail()).isEqualTo("owner@acme.test");
        assertThat(saved.getPasswordHash()).isEqualTo("hashed-value");
        assertThat(saved.getRole()).isEqualTo(Role.OWNER);
        assertThat(saved.isEmailVerified()).as("nobody has proved the email yet").isFalse();
        assertThat(saved.getTenant().getName()).isEqualTo("Acme Store");
        assertThat(saved.getTenant().getCountry()).isEqualTo("IN");
        assertThat(response.email()).isEqualTo("owner@acme.test");
    }

    @Test
    void register_usesTheCurrencyOfTheChosenCountry() {
        authService.register(new RegisterRequest("Acme", "owner@acme.test", "Str0ngPass!", "Asha", "us"));

        verify(chartOfAccountsService).createDefaultAccounts(any(), eq("USD"));
    }

    @Test
    void register_rejectsACountryThatIsNotSupported() {
        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Acme", "owner@acme.test", "Str0ngPass!", null, "KP")))
                .isInstanceOf(BadRequestException.class);
        verify(tenantRepository, never()).save(any());
    }

    @Test
    void register_rejectsWeakPasswords() {
        for (String weak : new String[] {"short1!", "password123", "aaaaaaaaaaaa", "owner-acme-99"}) {
            assertThatThrownBy(() -> authService.register(new RegisterRequest("Acme", "owner-acme@x.test", weak)))
                    .as(weak).isInstanceOf(BadRequestException.class);
        }
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void register_rejectsEmailThatAlreadyExists() {
        when(userRepository.emailExists("owner@acme.test")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Acme", "owner@acme.test", "Str0ngPass!")))
                .isInstanceOf(ConflictException.class);

        verify(tenantRepository, never()).save(any());
        verify(userRepository, never()).saveAndFlush(any());
        verify(chartOfAccountsService, never()).createDefaultAccounts(any(), any());
    }

    @Test
    void register_convertsUniqueViolationIntoConflict() {
        when(userRepository.saveAndFlush(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Acme", "owner@acme.test", "Str0ngPass!")))
                .isInstanceOf(ConflictException.class);
    }

    // ------------------------------------------------------------ password login

    @Test
    void login_startsASessionWhenCredentialsMatch() {
        User user = verifiedUser();
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Str0ngPass!", "stored-hash")).thenReturn(true);

        SessionService.Issued result = authService.login(new LoginRequest(" Owner@Acme.Test ", "Str0ngPass!"), CLIENT);

        assertThat(result).isSameAs(issued);
        verify(sessionService).start(user, SessionService.METHOD_PASSWORD, CLIENT);
    }

    @Test
    void login_rejectsWrongPassword_andCountsIt() {
        User user = verifiedUser();
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong-password", "stored-hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("owner@acme.test", "wrong-password"), CLIENT))
                .isInstanceOf(UnauthorizedException.class);

        assertThat(user.getFailedLogins()).isEqualTo(1);
        verify(sessionService, never()).start(any(), any(), any());
    }

    @Test
    void login_rejectsUnknownEmailButStillComparesAHash() {
        when(userRepository.findByEmailWithTenant("nobody@acme.test")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody@acme.test", "Str0ngPass!"), CLIENT))
                .isInstanceOf(UnauthorizedException.class);

        verify(passwordEncoder).matches(eq("Str0ngPass!"), any());
        verify(sessionService, never()).start(any(), any(), any());
    }

    @Test
    void login_locksTheAccountAfterTooManyWrongPasswords_evenForTheRightOne() {
        User user = verifiedUser();
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong-password", "stored-hash")).thenReturn(false);
        when(passwordEncoder.matches("Str0ngPass!", "stored-hash")).thenReturn(true);

        for (int i = 0; i < properties.maxFailedLogins(); i++) {
            assertThatThrownBy(() -> authService.login(new LoginRequest("owner@acme.test", "wrong-password"), CLIENT))
                    .isInstanceOf(UnauthorizedException.class);
        }

        assertThat(user.isLocked(NOW)).isTrue();
        assertThatThrownBy(() -> authService.login(new LoginRequest("owner@acme.test", "Str0ngPass!"), CLIENT))
                .isInstanceOf(TooManyRequestsException.class);
        verify(sessionService, never()).start(any(), any(), any());
    }

    @Test
    void login_slowsDownGuessingAtAnEmailThatDoesNotExist_exactlyLikeARealOne() {
        when(userRepository.findByEmailWithTenant("ghost@acme.test")).thenReturn(Optional.empty());

        for (int i = 0; i < properties.maxFailedLogins(); i++) {
            assertThatThrownBy(() -> authService.login(new LoginRequest("ghost@acme.test", "whatever-12"), CLIENT))
                    .isInstanceOf(UnauthorizedException.class);
        }
        assertThatThrownBy(() -> authService.login(new LoginRequest("ghost@acme.test", "whatever-12"), CLIENT))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void login_refusesAnEmailThatWasNeverConfirmed() {
        User user = new User(new Tenant("Acme", "IN"), "owner@acme.test", "stored-hash", Role.OWNER);
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Str0ngPass!", "stored-hash")).thenReturn(true);

        assertThatThrownBy(() -> authService.login(new LoginRequest("owner@acme.test", "Str0ngPass!"), CLIENT))
                .isInstanceOfSatisfying(ForbiddenException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthService.EMAIL_NOT_VERIFIED));
        verify(sessionService, never()).start(any(), any(), any());
    }

    @Test
    void login_neverWorksForAnAccountWithoutAPassword() {
        User user = User.withoutPassword(new Tenant("Acme", "IN"), Role.OWNER);
        user.verifyEmail("owner@acme.test", NOW);
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(any(), any())).thenReturn(true);

        assertThatThrownBy(() -> authService.login(new LoginRequest("owner@acme.test", "not-a-real-password"), CLIENT))
                .isInstanceOf(UnauthorizedException.class);
    }

    // ------------------------------------------------------------ codes

    private UUID correctCode(OtpChannel channel, String destination, OtpPurpose purpose) {
        UUID challengeId = UUID.randomUUID();
        when(otpService.verify(challengeId, "123456", purpose))
                .thenReturn(Optional.of(new OtpService.Verified(channel, destination, purpose)));
        return challengeId;
    }

    @Test
    void verifyCode_signsInAKnownPhone() {
        User user = User.withoutPassword(new Tenant("Acme", "IN"), Role.OWNER);
        when(userRepository.findByPhoneWithTenant("+919876543210")).thenReturn(Optional.of(user));
        UUID challengeId = correctCode(OtpChannel.SMS, "+919876543210", OtpPurpose.LOGIN);

        SignInOutcome outcome = authService.verifyCode(challengeId, "123456", null, CLIENT);

        assertThat(outcome.isSignedIn()).isTrue();
        assertThat(user.getPhone()).isEqualTo("+919876543210");
        verify(sessionService).start(user, SessionService.METHOD_PHONE_CODE, CLIENT);
    }

    @Test
    void verifyCode_givesANewPhoneASignupTicket_notASession() {
        when(userRepository.findByPhoneWithTenant("+919876543210")).thenReturn(Optional.empty());
        UUID challengeId = correctCode(OtpChannel.SMS, "+919876543210", OtpPurpose.LOGIN);

        SignInOutcome outcome = authService.verifyCode(challengeId, "123456", null, CLIENT);

        assertThat(outcome.isSignedIn()).isFalse();
        assertThat(authService.readTicket(outcome.signupTicket())).get()
                .isEqualTo(new SignupTicket(SignupTicket.PHONE, null, "+919876543210", null, null));
        verify(sessionService, never()).start(any(), any(), any());
    }

    @Test
    void verifyCode_confirmingAnEmailFromAnotherBrowser_removesThePasswordSomeoneElseSet() {
        // An attacker registered the victim's email with a password, hoping it would work one day.
        User squatted = new User(new Tenant("Acme", "IN"), "owner@acme.test", "attackers-hash", Role.OWNER);
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(squatted));
        UUID challengeId = correctCode(OtpChannel.EMAIL, "owner@acme.test", OtpPurpose.LOGIN);

        SignInOutcome outcome = authService.verifyCode(challengeId, "123456", null, CLIENT);

        assertThat(outcome.isSignedIn()).isTrue();
        assertThat(squatted.isEmailVerified()).isTrue();
        assertThat(squatted.hasPassword()).as("the unproven password must never start working").isFalse();
        verify(sessionService).revokeAll(squatted.getId(), null, "EMAIL_CLAIMED");
    }

    @Test
    void verifyCode_confirmingFromTheBrowserThatRegistered_keepsThePassword() {
        User fresh = new User(new Tenant("Acme", "IN"), "owner@acme.test", "my-hash", Role.OWNER);
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(fresh));
        UUID challengeId = correctCode(OtpChannel.EMAIL, "owner@acme.test", OtpPurpose.LOGIN);

        authService.verifyCode(challengeId, "123456", authService.registrationTicket("Owner@Acme.test"), CLIENT);

        assertThat(fresh.isEmailVerified()).isTrue();
        assertThat(fresh.getPasswordHash()).isEqualTo("my-hash");
    }

    @Test
    void verifyCode_aRegistrationTicketForADifferentEmail_doesNotProtectThePassword() {
        User squatted = new User(new Tenant("Acme", "IN"), "owner@acme.test", "attackers-hash", Role.OWNER);
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(squatted));
        UUID challengeId = correctCode(OtpChannel.EMAIL, "owner@acme.test", OtpPurpose.LOGIN);

        authService.verifyCode(challengeId, "123456", authService.registrationTicket("someone@else.test"), CLIENT);

        assertThat(squatted.hasPassword()).isFalse();
    }

    @Test
    void verifyCode_rejectsAWrongCode() {
        UUID challengeId = UUID.randomUUID();
        when(otpService.verify(challengeId, "000000", OtpPurpose.LOGIN)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.verifyCode(challengeId, "000000", null, CLIENT))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void requestCode_forAPasswordReset_looksTheSameWhetherOrNotTheEmailHasAnAccount() {
        when(userRepository.emailExists("ghost@acme.test")).thenReturn(false);
        when(userRepository.emailExists("owner@acme.test")).thenReturn(true);

        authService.requestCode(OtpChannel.EMAIL, "ghost@acme.test", null, OtpPurpose.RESET, CLIENT);
        authService.requestCode(OtpChannel.EMAIL, "owner@acme.test", null, OtpPurpose.RESET, CLIENT);

        verify(otpService).request(OtpChannel.EMAIL, "ghost@acme.test", OtpPurpose.RESET, CLIENT, false);
        verify(otpService).request(OtpChannel.EMAIL, "owner@acme.test", OtpPurpose.RESET, CLIENT, true);
    }

    @Test
    void requestCode_normalisesAnIndianMobileNumber_andRefusesALandline() {
        authService.requestCode(OtpChannel.SMS, "98765 43210", "IN", OtpPurpose.LOGIN, CLIENT);
        verify(otpService).request(OtpChannel.SMS, "+919876543210", OtpPurpose.LOGIN, CLIENT, true);

        assertThatThrownBy(() -> authService.requestCode(OtpChannel.SMS, "011 2345 6789", "IN", OtpPurpose.LOGIN, CLIENT))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> authService.requestCode(OtpChannel.SMS, "+850 191 234 5678", "IN", OtpPurpose.LOGIN, CLIENT))
                .as("a country codes are not sent to").isInstanceOf(BadRequestException.class);
    }

    @Test
    void resetPassword_setsThePassword_andSignsEveryDeviceOut() {
        User user = verifiedUser();
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(user));
        UUID challengeId = correctCode(OtpChannel.EMAIL, "owner@acme.test", OtpPurpose.RESET);
        when(passwordEncoder.encode("a-brand-new-phrase")).thenReturn("new-hash");

        authService.resetPassword(challengeId, "123456", "a-brand-new-phrase", CLIENT);

        assertThat(user.getPasswordHash()).isEqualTo("new-hash");
        verify(sessionService).revokeAll(user.getId(), null, "PASSWORD_RESET");
    }

    // ------------------------------------------------------------ Google

    @Test
    void google_signsInSomeoneAlreadyLinked() {
        User user = verifiedUser();
        when(userRepository.findByGoogleSubjectWithTenant("g-1")).thenReturn(Optional.of(user));

        SignInOutcome outcome = authService.signInWithGoogle(
                new GoogleIdentity("g-1", "owner@acme.test", true, "Asha"), CLIENT);

        assertThat(outcome.isSignedIn()).isTrue();
    }

    @Test
    void google_refusesAnUnverifiedGoogleEmail() {
        when(userRepository.findByGoogleSubjectWithTenant("g-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.signInWithGoogle(
                new GoogleIdentity("g-1", "owner@acme.test", false, "Asha"), CLIENT))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void google_linkingToAnUnconfirmedPasswordAccount_removesThatPassword() {
        // Someone registered this email with a password but never proved it was theirs.
        User squatted = new User(new Tenant("Acme", "IN"), "owner@acme.test", "attackers-hash", Role.OWNER);
        when(userRepository.findByGoogleSubjectWithTenant("g-1")).thenReturn(Optional.empty());
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(squatted));

        SignInOutcome outcome = authService.signInWithGoogle(
                new GoogleIdentity("g-1", "Owner@Acme.test", true, "Asha"), CLIENT);

        assertThat(outcome.isSignedIn()).isTrue();
        assertThat(squatted.hasPassword()).isFalse();
        assertThat(squatted.getGoogleSubject()).isEqualTo("g-1");
        assertThat(squatted.isEmailVerified()).isTrue();
        verify(sessionService).revokeAll(squatted.getId(), null, "GOOGLE_LINKED");
    }

    @Test
    void google_keepsThePasswordOfAConfirmedAccount() {
        User user = verifiedUser();
        when(userRepository.findByGoogleSubjectWithTenant("g-1")).thenReturn(Optional.empty());
        when(userRepository.findByEmailWithTenant("owner@acme.test")).thenReturn(Optional.of(user));

        authService.signInWithGoogle(new GoogleIdentity("g-1", "owner@acme.test", true, "Asha"), CLIENT);

        assertThat(user.hasPassword()).isTrue();
        assertThat(user.getGoogleSubject()).isEqualTo("g-1");
    }

    // ------------------------------------------------------------ finishing a sign-up

    private String ticketFor(SignupTicket ticket) {
        return sealer.seal(SignupTicket.PURPOSE, ticket, AuthService.SIGNUP_TICKET_LIFETIME);
    }

    @Test
    void completeSignup_createsAnIndianBusinessInRupees_withAVerifiedPhone() {
        String ticket = ticketFor(new SignupTicket(SignupTicket.PHONE, null, "+919876543210", null, null));

        authService.completeSignup(ticket, new CompleteSignup("Chai Point", "Asha Rao", "IN", "27AAPFU0939F1ZV"), CLIENT);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        verify(chartOfAccountsService).createDefaultAccounts(any(), eq("INR"));
        User saved = captor.getValue();
        assertThat(saved.getPhone()).isEqualTo("+919876543210");
        assertThat(saved.getPhoneVerifiedAt()).isEqualTo(NOW);
        assertThat(saved.hasPassword()).isFalse();
        assertThat(saved.getFullName()).isEqualTo("Asha Rao");
        assertThat(saved.getTenant().getGstin()).isEqualTo("27AAPFU0939F1ZV");
    }

    @Test
    void completeSignup_rejectsAGstinWithAWrongCheckCharacter() {
        String ticket = ticketFor(new SignupTicket(SignupTicket.PHONE, null, "+919876543210", null, null));

        assertThatThrownBy(() -> authService.completeSignup(
                ticket, new CompleteSignup("Chai Point", null, "IN", "27AAPFU0939F1ZX"), CLIENT))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void completeSignup_needsAGenuineTicket() {
        CompleteSignup request = new CompleteSignup("Chai Point", null, "IN", null);

        assertThatThrownBy(() -> authService.completeSignup(null, request, CLIENT))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> authService.completeSignup("made-up-ticket", request, CLIENT))
                .isInstanceOf(UnauthorizedException.class);
        // A cookie sealed by this server for a different job is not a sign-up ticket either.
        String wrongPurpose = sealer.seal("oauth-google",
                new SignupTicket(SignupTicket.PHONE, null, "+919876543210", null, null),
                AuthService.SIGNUP_TICKET_LIFETIME);
        assertThatThrownBy(() -> authService.completeSignup(wrongPurpose, request, CLIENT))
                .isInstanceOf(UnauthorizedException.class);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void completeSignup_refusesAPhoneThatGotAnAccountInTheMeantime() {
        String ticket = ticketFor(new SignupTicket(SignupTicket.PHONE, null, "+919876543210", null, null));
        when(userRepository.phoneExists("+919876543210")).thenReturn(true);

        assertThatThrownBy(() -> authService.completeSignup(
                ticket, new CompleteSignup("Chai Point", null, "IN", null), CLIENT))
                .isInstanceOf(ConflictException.class);
    }
}
