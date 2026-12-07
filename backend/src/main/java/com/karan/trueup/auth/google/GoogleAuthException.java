package com.karan.trueup.auth.google;

public class GoogleAuthException extends RuntimeException {

    public GoogleAuthException(String message) {
        super(message);
    }

    public GoogleAuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
