package com.karan.trueup.auth.support;

import java.util.Locale;
import java.util.regex.Pattern;

/** India's GST registration number: 15 characters, the last of which is a check character. */
public final class Gstin {

    private static final Pattern SHAPE = Pattern.compile("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]");
    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private Gstin() {
    }

    public static String normalize(String raw) {
        return raw == null ? "" : raw.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
    }

    /** True only if the shape is right and the check character matches, which catches most typing mistakes. */
    public static boolean isValid(String gstin) {
        if (gstin == null || !SHAPE.matcher(gstin).matches()) {
            return false;
        }
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int product = ALPHABET.indexOf(gstin.charAt(i)) * (i % 2 == 0 ? 1 : 2);
            sum += product / 36 + product % 36;
        }
        int check = (36 - sum % 36) % 36;
        return gstin.charAt(14) == ALPHABET.charAt(check);
    }
}
