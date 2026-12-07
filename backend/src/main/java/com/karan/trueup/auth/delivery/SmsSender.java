package com.karan.trueup.auth.delivery;

/** Sends a one-time code by text message. */
public interface SmsSender {

    /** @param phone E.164, for example +919876543210 */
    void sendCode(String phone, String code, int validMinutes);

    /** False for the development sender, which only writes to the server log. */
    default boolean isReal() {
        return true;
    }
}
