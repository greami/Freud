package com.fraud.engine.parser;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Tabelle di supporto per i parser: codici valuta/paese ISO e cambio fisso indicativo verso EUR. */
final class IsoCodes {

    private static final Map<String, String> ALPHA3_TO_ALPHA2 = new HashMap<>();
    private static final Map<Integer, Currency> NUMERIC_TO_CURRENCY = new HashMap<>();
    private static final Map<String, Double> EUR_RATES = Map.of(
            "EUR", 1.0, "USD", 0.92, "GBP", 1.17, "CHF", 1.04, "JPY", 0.0060,
            "CNY", 0.13, "BRL", 0.17, "AUD", 0.61, "CAD", 0.68, "RUB", 0.010);

    static {
        for (String iso2 : Locale.getISOCountries()) {
            ALPHA3_TO_ALPHA2.put(Locale.of("", iso2).getISO3Country(), iso2);
        }
        for (Currency c : Currency.getAvailableCurrencies()) {
            NUMERIC_TO_CURRENCY.putIfAbsent(c.getNumericCode(), c);
        }
    }

    private IsoCodes() {
    }

    static String alpha2(String alpha3) {
        String r = ALPHA3_TO_ALPHA2.get(alpha3);
        if (r == null) {
            throw new InvalidMessageException("Paese ISO alpha-3 sconosciuto: " + alpha3);
        }
        return r;
    }

    static Currency currencyByNumeric(String numeric) {
        Currency c = NUMERIC_TO_CURRENCY.get(Integer.parseInt(numeric));
        if (c == null) {
            throw new InvalidMessageException("Valuta ISO numerica sconosciuta: " + numeric);
        }
        return c;
    }

    static BigDecimal toEur(BigDecimal amount, String currency) {
        double rate = EUR_RATES.getOrDefault(currency, 1.0);
        return amount.multiply(BigDecimal.valueOf(rate)).setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
