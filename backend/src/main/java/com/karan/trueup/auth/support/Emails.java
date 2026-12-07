package com.karan.trueup.auth.support;

import com.karan.trueup.common.exception.BadRequestException;

import java.util.Locale;
import java.util.regex.Pattern;

public final class Emails {

    private static final Pattern SHAPE = Pattern.compile("[^@ \t\r\n]+@[^@ \t\r\n]+[.][^@ \t\r\n]{2,}");

    private Emails() {
    }

    /** Trims and lower-cases, so the same address always compares equal. Refuses anything not address-shaped. */
    public static String normalize(String raw) {
        String email = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 320 || !SHAPE.matcher(email).matches()) {
            throw new BadRequestException("That doesn't look like a valid email address.");
        }
        return email;
    }
}
