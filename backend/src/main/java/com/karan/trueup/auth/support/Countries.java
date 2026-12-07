package com.karan.trueup.auth.support;

import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.karan.trueup.common.exception.BadRequestException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The countries TrueUp works in: where a business can be, and where a code may be sent by SMS. */
@Component
public class Countries {

    public record Country(String code, String name, String dialCode, String currency) {
    }

    private final Map<String, Country> byCode = new LinkedHashMap<>();
    private final String defaultCountry;

    public Countries(AuthProperties properties) {
        PhoneNumberUtil phoneUtil = PhoneNumberUtil.getInstance();
        for (String code : properties.allowedRegions()) {
            int dial = phoneUtil.getCountryCodeForRegion(code);
            Locale locale = Locale.of("", code);
            if (dial == 0 || locale.getDisplayCountry(Locale.ENGLISH).equals(code)) {
                throw new IllegalStateException("trueup.auth.allowed-regions has an unknown country: " + code);
            }
            String currency = Currency.getInstance(locale).getCurrencyCode();
            byCode.put(code, new Country(code, locale.getDisplayCountry(Locale.ENGLISH), "+" + dial, currency));
        }
        if (!byCode.containsKey(properties.defaultCountry())) {
            throw new IllegalStateException("trueup.auth.default-country must be one of the allowed regions");
        }
        this.defaultCountry = properties.defaultCountry();
    }

    public List<Country> all() {
        return new ArrayList<>(byCode.values());
    }

    public String defaultCountry() {
        return defaultCountry;
    }

    public Optional<Country> find(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(byCode.get(code.trim().toUpperCase(Locale.ROOT)));
    }

    public boolean isSupported(String code) {
        return find(code).isPresent();
    }

    /** The country to use for a new business: the one asked for, or the default when none was given. */
    public Country resolve(String requested) {
        if (requested == null || requested.isBlank()) {
            return byCode.get(defaultCountry);
        }
        return find(requested).orElseThrow(() -> new BadRequestException("TrueUp is not available in that country yet."));
    }
}
