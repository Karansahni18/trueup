package com.karan.trueup.auth.delivery;

/** Sends a one-time code by email. */
public interface EmailSender {

    void sendCode(String email, String code, int validMinutes);

    /** False for the development sender, which only writes to the server log. */
    default boolean isReal() {
        return true;
    }
}
