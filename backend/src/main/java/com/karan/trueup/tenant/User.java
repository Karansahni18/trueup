package com.karan.trueup.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * A person who can sign in. They are known by at least one of: an email, a phone number, a Google identity.
 * A password is optional, because someone who signs in with a code or with Google never needs one.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(length = 320)
    private String email;

    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Column(name = "full_name", length = 120)
    private String fullName;

    /** E.164, for example +919876543210. */
    @Column(length = 16)
    private String phone;

    /** Google's stable id for the person (the "sub" claim). Emails can change, this cannot. */
    @Column(name = "google_subject", length = 255)
    private String googleSubject;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "phone_verified_at")
    private Instant phoneVerifiedAt;

    @Column(name = "failed_logins", nullable = false)
    private int failedLogins;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected User() {
        // required by JPA
    }

    /** Someone who signs up with an email and a password. */
    public User(Tenant tenant, String email, String passwordHash, Role role) {
        this.tenant = tenant;
        this.email = email == null ? null : email.toLowerCase(Locale.ROOT);
        this.passwordHash = passwordHash;
        this.role = role;
    }

    /** Someone who signs up without a password: by phone code, email code or Google. */
    public static User withoutPassword(Tenant tenant, Role role) {
        return new User(tenant, null, null, role);
    }

    public UUID getId() {
        return id;
    }

    public Tenant getTenant() {
        return tenant;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPhone() {
        return phone;
    }

    public String getGoogleSubject() {
        return googleSubject;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public Instant getPhoneVerifiedAt() {
        return phoneVerifiedAt;
    }

    public int getFailedLogins() {
        return failedLogins;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public Role getRole() {
        return role;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** The person proved they own this email (a code we sent, or Google vouching for it). */
    public void verifyEmail(String email, Instant now) {
        this.email = email.toLowerCase(Locale.ROOT);
        if (this.emailVerifiedAt == null) {
            this.emailVerifiedAt = now;
        }
    }

    /** The person proved they own this phone by typing the code we sent to it. */
    public void verifyPhone(String phone, Instant now) {
        this.phone = phone;
        this.phoneVerifiedAt = now;
    }

    public void linkGoogle(String subject) {
        this.googleSubject = subject;
    }

    public void changePassword(String passwordHash, Instant now) {
        this.passwordHash = passwordHash;
        this.passwordChangedAt = now;
        this.failedLogins = 0;
        this.lockedUntil = null;
    }

    /** Same password, stronger hash. Done quietly at sign-in when the hashing cost has been raised. */
    public void upgradePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    /** Removes a password nobody proved they own, so it can never be used to get in. */
    public void clearPassword() {
        this.passwordHash = null;
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    /** Counts a wrong password. Returns true if this one locked the account. */
    public boolean recordFailedLogin(Instant now, int maxFailures, java.time.Duration lockFor) {
        failedLogins++;
        if (failedLogins >= maxFailures) {
            lockedUntil = now.plus(lockFor);
            failedLogins = 0;
            return true;
        }
        return false;
    }

    public void recordSuccessfulLogin(Instant now) {
        failedLogins = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }
}
