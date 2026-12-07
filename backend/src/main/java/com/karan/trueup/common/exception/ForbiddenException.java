package com.karan.trueup.common.exception;

/** The request is understood and the caller is known, but they may not do this. */
public class ForbiddenException extends RuntimeException {

    private final String code;

    public ForbiddenException(String message) {
        this(null, message);
    }

    /** The code lets the web app react to a specific case, for example EMAIL_NOT_VERIFIED. */
    public ForbiddenException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
