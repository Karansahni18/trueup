package com.karan.trueup.auth.google;

/** The two conversations with Google in the OAuth 2.0 authorization-code flow. */
public interface GoogleOAuthClient {

    /** False until a Google client id and secret are configured; the button is hidden then. */
    boolean isConfigured();

    /** Where to send the browser so the person can choose their Google account. */
    String authorizationUrl(String state, String nonce, String codeChallenge);

    /**
     * Swaps the one-time code Google sent back for the person's identity.
     * Throws GoogleAuthException unless every check on Google's answer passes.
     */
    GoogleIdentity exchange(String code, String codeVerifier, String expectedNonce);
}
