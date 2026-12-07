package com.karan.trueup.auth.delivery;

/** The SMS or email provider did not accept the message. */
public class DeliveryException extends RuntimeException {

    public DeliveryException(String message) {
        super(message);
    }

    public DeliveryException(String message, Throwable cause) {
        super(message, cause);
    }
}
