package com.karan.trueup.auth.delivery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * For development only: nothing is sent, the code is written to the server log instead.
 * Used when no email server is configured, so the app can be tried without any accounts.
 */
public class LogEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LogEmailSender.class);

    @Override
    public void sendCode(String email, String code, int validMinutes) {
        log.warn("DEVELOPMENT ONLY - no email server configured. Code for {} is {} (valid {} min)",
                email, code, validMinutes);
    }

    @Override
    public boolean isReal() {
        return false;
    }
}
