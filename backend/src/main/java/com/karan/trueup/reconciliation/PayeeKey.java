package com.karan.trueup.reconciliation;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Boils a bank narration down to the words that say who it was with and what for, so that
 * this month's "NEFT DR-ICIC0001234-SHREE PROPERTIES-OFFICE RENT" is recognised as the same thing
 * as last month's, even though the reference numbers differ.
 */
public final class PayeeKey {

    /** How the money moved, and filler words. They say nothing about who it was with. */
    private static final Set<String> NOISE = Set.of(
            "UPI", "NEFT", "IMPS", "RTGS", "ACH", "NACH", "ECS", "POS", "ATM", "WDL", "TRF", "TRANSFER", "PAYMENT",
            "PAY", "PAID", "BILL", "BILLPAY", "DEBIT", "CREDIT", "CARD", "TXN", "REF", "REFNO", "INV", "INVOICE",
            "ORDER", "THE", "FOR", "FROM", "AND", "BANK", "LTD", "LIMITED", "PVT", "PRIVATE", "INC", "LLC", "LLP",
            "CORP", "CORPORATION", "COMPANY", "INDIA", "VIA", "WITH", "ONLINE", "MOBILE", "NET", "BANKING");

    private static final int MAX_WORDS = 5;

    private PayeeKey() {
    }

    /** The distinct meaningful words, upper-cased, in the order they appear. Empty if nothing is left. */
    public static Set<String> words(String description) {
        Set<String> words = new LinkedHashSet<>();
        if (description == null) {
            return words;
        }
        for (String token : description.toUpperCase(Locale.ROOT).split("[^A-Z0-9]+")) {
            // A token with a digit in it is a reference, an IFSC code or an amount, never a name.
            if (token.length() < 3 || token.chars().anyMatch(Character::isDigit) || NOISE.contains(token)) {
                continue;
            }
            words.add(token);
            if (words.size() == MAX_WORDS) {
                break;
            }
        }
        return words;
    }

    /** One comparable string, or an empty string when the narration has no usable words. */
    public static String of(String description) {
        Set<String> words = words(description);
        // A single short word ("RENT", "FEE") is too vague to treat two lines as the same payee.
        if (words.isEmpty() || (words.size() == 1 && words.iterator().next().length() < 5)) {
            return "";
        }
        return String.join(" ", words);
    }

    /** How alike two narrations are, from 0 (nothing in common) to 1 (the same words). */
    public static double similarity(String a, String b) {
        Set<String> first = words(a);
        Set<String> second = words(b);
        if (first.isEmpty() || second.isEmpty()) {
            return 0;
        }
        long shared = first.stream().filter(second::contains).count();
        return (double) shared / (first.size() + second.size() - shared);
    }
}
