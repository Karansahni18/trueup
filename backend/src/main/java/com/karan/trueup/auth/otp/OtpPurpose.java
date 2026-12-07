package com.karan.trueup.auth.otp;

/** Why a code was sent. A code sent for one reason is refused for any other. */
public enum OtpPurpose {
    /** Sign in, or sign up if the phone or email is new. */
    LOGIN,
    /** Choose a new password after forgetting the old one. */
    RESET,
    /** Add a phone or email to the account that is already signed in. */
    LINK
}
