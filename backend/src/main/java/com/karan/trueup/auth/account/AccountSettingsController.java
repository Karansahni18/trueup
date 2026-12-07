package com.karan.trueup.auth.account;

import com.karan.trueup.auth.AuthenticatedUser;
import com.karan.trueup.auth.SessionDetails;
import com.karan.trueup.auth.account.ProfileService.ActivityView;
import com.karan.trueup.auth.account.ProfileService.MeResponse;
import com.karan.trueup.auth.account.ProfileService.SessionView;
import com.karan.trueup.auth.dto.AuthRequests.BusinessUpdate;
import com.karan.trueup.auth.dto.AuthRequests.CodeVerification;
import com.karan.trueup.auth.dto.AuthRequests.ContactCodeRequest;
import com.karan.trueup.auth.dto.AuthRequests.PasswordChange;
import com.karan.trueup.auth.dto.AuthRequests.ProfileUpdate;
import com.karan.trueup.auth.otp.OtpChannel;
import com.karan.trueup.auth.otp.OtpService;
import com.karan.trueup.auth.session.SessionService;
import com.karan.trueup.auth.support.ClientInfo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Everything here acts on the signed-in person only: the user id always comes from the verified token. */
@RestController
@RequestMapping("/api")
public class AccountSettingsController {

    private final ProfileService profileService;
    private final SessionService sessionService;

    public AccountSettingsController(ProfileService profileService, SessionService sessionService) {
        this.profileService = profileService;
        this.sessionService = sessionService;
    }

    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return profileService.me(user.userId());
    }

    @PatchMapping("/account/profile")
    public MeResponse updateProfile(@AuthenticationPrincipal AuthenticatedUser user,
                                    @Valid @RequestBody ProfileUpdate request) {
        return profileService.updateProfile(user.userId(), request.fullName());
    }

    @PatchMapping("/account/business")
    public MeResponse updateBusiness(@AuthenticationPrincipal AuthenticatedUser user,
                                     @Valid @RequestBody BusinessUpdate request) {
        return profileService.updateBusiness(user.userId(), request.name(), request.gstin());
    }

    @PostMapping("/account/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthenticatedUser user,
                                               Authentication authentication,
                                               @Valid @RequestBody PasswordChange request,
                                               HttpServletRequest http) {
        profileService.changePassword(user.userId(), SessionDetails.currentSessionId(authentication),
                request.currentPassword(), request.newPassword(), ClientInfo.from(http));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/account/contact/code")
    public OtpService.Sent requestContactCode(@AuthenticationPrincipal AuthenticatedUser user,
                                              @Valid @RequestBody ContactCodeRequest request,
                                              HttpServletRequest http) {
        return profileService.requestContactCode(user.userId(),
                OtpChannel.valueOf(request.channel().toUpperCase(Locale.ROOT)),
                request.destination(), request.country(), ClientInfo.from(http));
    }

    @PostMapping("/account/contact/verify")
    public MeResponse confirmContact(@AuthenticationPrincipal AuthenticatedUser user,
                                     @Valid @RequestBody CodeVerification request,
                                     HttpServletRequest http) {
        return profileService.confirmContact(user.userId(), request.challengeId(), request.code(),
                ClientInfo.from(http));
    }

    @GetMapping("/account/sessions")
    public List<SessionView> sessions(@AuthenticationPrincipal AuthenticatedUser user,
                                      Authentication authentication) {
        return profileService.sessions(user.userId(), SessionDetails.currentSessionId(authentication));
    }

    @DeleteMapping("/account/sessions/{sessionId}")
    public ResponseEntity<Void> revokeSession(@AuthenticationPrincipal AuthenticatedUser user,
                                              @PathVariable UUID sessionId, HttpServletRequest http) {
        sessionService.revoke(user.userId(), sessionId, ClientInfo.from(http));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/account/sessions/revoke-others")
    public Map<String, Integer> revokeOtherSessions(@AuthenticationPrincipal AuthenticatedUser user,
                                                    Authentication authentication) {
        UUID current = SessionDetails.currentSessionId(authentication);
        return Map.of("revoked", sessionService.revokeAll(user.userId(), current, "REVOKED_BY_USER"));
    }

    @GetMapping("/account/activity")
    public List<ActivityView> activity(@AuthenticationPrincipal AuthenticatedUser user) {
        return profileService.activity(user.userId());
    }
}
