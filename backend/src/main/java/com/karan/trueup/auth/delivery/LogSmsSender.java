package com.karan.trueup.auth.delivery;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * For development only: nothing is sent, the code is written to the server log instead.
 * Used when no SMS provider is configured, so the app can be tried without any accounts.
 */
public class LogSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(LogSmsSender.class);

    @Override
    public void sendCode(String phone, String code, int validMinutes) {
        log.warn("DEVELOPMENT ONLY - no SMS provider configured. Code for {} is {} (valid {} min)",
                phone, code, validMinutes);
    }

    @Override
    public boolean isReal() {
        return false;
    }
}
