-- Sign-in by phone, email code and Google, plus revocable sessions and a security log.

-- Businesses: where they are (decides currency and date style) and an optional Indian GSTIN.
ALTER TABLE tenants ADD COLUMN country VARCHAR(2) NOT NULL DEFAULT 'US';
ALTER TABLE tenants ALTER COLUMN country DROP DEFAULT;
ALTER TABLE tenants ADD COLUMN gstin VARCHAR(15);
ALTER TABLE tenants ADD CONSTRAINT ck_tenants_country CHECK (country ~ '^[A-Z]{2}$');
ALTER TABLE tenants ADD CONSTRAINT ck_tenants_gstin
    CHECK (gstin IS NULL OR gstin ~ '^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$');

-- Users: a person may now have a phone, an email, a Google identity, or any mix. A password is optional.
ALTER TABLE users ALTER COLUMN email DROP NOT NULL;
ALTER TABLE users ALTER COLUMN password_hash DROP NOT NULL;
ALTER TABLE users ADD COLUMN full_name           VARCHAR(120);
ALTER TABLE users ADD COLUMN phone               VARCHAR(16);
ALTER TABLE users ADD COLUMN google_subject      VARCHAR(255);
ALTER TABLE users ADD COLUMN email_verified_at   TIMESTAMPTZ;
ALTER TABLE users ADD COLUMN phone_verified_at   TIMESTAMPTZ;
ALTER TABLE users ADD COLUMN failed_logins       INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN locked_until        TIMESTAMPTZ;
ALTER TABLE users ADD COLUMN last_login_at       TIMESTAMPTZ;
ALTER TABLE users ADD COLUMN password_changed_at TIMESTAMPTZ;

ALTER TABLE users ADD CONSTRAINT ck_users_has_identifier
    CHECK (email IS NOT NULL OR phone IS NOT NULL OR google_subject IS NOT NULL);
ALTER TABLE users ADD CONSTRAINT ck_users_phone_e164 CHECK (phone IS NULL OR phone ~ '^\+[1-9][0-9]{6,14}$');
ALTER TABLE users ADD CONSTRAINT ck_users_failed_logins CHECK (failed_logins >= 0);

CREATE UNIQUE INDEX uq_users_phone ON users (phone) WHERE phone IS NOT NULL;
CREATE UNIQUE INDEX uq_users_google_subject ON users (google_subject) WHERE google_subject IS NOT NULL;

-- One row per signed-in device. Only hashes of the refresh token are stored, never the token itself.
CREATE TABLE auth_sessions (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash          VARCHAR(64)  NOT NULL,
    previous_token_hash VARCHAR(64),
    method              VARCHAR(20)  NOT NULL,
    ip_address          VARCHAR(45),
    user_agent          VARCHAR(300),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_used_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at          TIMESTAMPTZ  NOT NULL,
    absolute_expires_at TIMESTAMPTZ  NOT NULL,
    revoked_at          TIMESTAMPTZ,
    revoked_reason      VARCHAR(30),
    CONSTRAINT uq_auth_sessions_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_auth_sessions_method CHECK (method IN ('PASSWORD', 'EMAIL_CODE', 'PHONE_CODE', 'GOOGLE'))
);

CREATE INDEX idx_auth_sessions_user ON auth_sessions (user_id);
CREATE INDEX idx_auth_sessions_previous_hash ON auth_sessions (previous_token_hash)
    WHERE previous_token_hash IS NOT NULL;

-- One-time codes sent by SMS or email. Only a keyed hash of the code is stored.
CREATE TABLE otp_challenges (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    channel     VARCHAR(10)  NOT NULL,
    destination VARCHAR(320) NOT NULL,
    purpose     VARCHAR(10)  NOT NULL,
    code_hash   VARCHAR(64)  NOT NULL,
    attempts    INTEGER      NOT NULL DEFAULT 0,
    ip_address  VARCHAR(45),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ  NOT NULL,
    consumed_at TIMESTAMPTZ,
    CONSTRAINT ck_otp_channel CHECK (channel IN ('SMS', 'EMAIL')),
    CONSTRAINT ck_otp_purpose CHECK (purpose IN ('LOGIN', 'RESET', 'LINK')),
    CONSTRAINT ck_otp_attempts CHECK (attempts >= 0)
);

CREATE INDEX idx_otp_destination_created ON otp_challenges (destination, created_at);

-- What happened to an account and when: shown to the user and useful after an incident.
CREATE TABLE auth_events (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID REFERENCES users (id) ON DELETE CASCADE,
    type       VARCHAR(40)  NOT NULL,
    detail     VARCHAR(300),
    ip_address VARCHAR(45),
    user_agent VARCHAR(300),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_auth_events_user_created ON auth_events (user_id, created_at DESC);
