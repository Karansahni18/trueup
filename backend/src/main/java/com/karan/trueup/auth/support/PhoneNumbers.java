package com.karan.trueup.auth.support;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat;
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;
import com.karan.trueup.common.exception.BadRequestException;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;

/** Reads what a person typed as a phone number and turns it into one exact, comparable form (E.164). */
@Component
public class PhoneNumbers {

    private static final Set<PhoneNumberType> CAN_RECEIVE_SMS = EnumSet.of(
            PhoneNumberType.MOBILE, PhoneNumberType.FIXED_LINE_OR_MOBILE);
    private static final String INVALID = "That doesn't look like a valid mobile number.";

    private final PhoneNumberUtil util = PhoneNumberUtil.getInstance();
    private final Countries countries;

    public PhoneNumbers(Countries countries) {
        this.countries = countries;
    }

    /**
     * Accepts "98765 43210" with a country, or a full "+91 98765 43210". Returns +919876543210.
     * Refuses landlines, impossible numbers, and countries TrueUp does not send codes to
     * (which also stops people running up an SMS bill on expensive foreign routes).
     */
    public String normalize(String raw, String country) {
        if (raw == null || raw.isBlank() || raw.length() > 32) {
            throw new BadRequestException(INVALID);
        }
        String region = countries.find(country).map(Countries.Country::code).orElse(countries.defaultCountry());
        PhoneNumber number;
        try {
            number = util.parse(raw, region);
        } catch (NumberParseException ex) {
            throw new BadRequestException(INVALID);
        }
        if (!util.isValidNumber(number) || !CAN_RECEIVE_SMS.contains(util.getNumberType(number))) {
            throw new BadRequestException(INVALID);
        }
        if (!countries.isSupported(util.getRegionCodeForNumber(number))) {
            throw new BadRequestException("We can't send codes to that country yet.");
        }
        return util.format(number, PhoneNumberFormat.E164);
    }

    /** +919876543210 becomes "+91 ••••••3210", safe to show on screen and in logs. */
    public static String mask(String e164) {
        if (e164 == null || e164.length() < 8) {
            return "••••";
        }
        int dialLength = Math.min(e164.length() - 7, 4);
        try {
            dialLength = String.valueOf(PhoneNumberUtil.getInstance().parse(e164, null).getCountryCode()).length() + 1;
        } catch (NumberParseException ex) {
            // keep the guess
        }
        String national = e164.substring(dialLength);
        String hidden = "•".repeat(Math.max(0, national.length() - 4));
        return e164.substring(0, dialLength) + " " + hidden + national.substring(Math.max(0, national.length() - 4));
    }

    /** owner@acme.in becomes "o••••@acme.in". */
    public static String maskEmail(String email) {
        if (email == null) {
            return "••••";
        }
        int at = email.indexOf('@');
        if (at < 1) {
            return "••••";
        }
        return email.charAt(0) + "•".repeat(Math.min(6, Math.max(2, at - 1))) + email.substring(at);
    }
}
