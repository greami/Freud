package com.fraud.generator;

import java.math.BigDecimal;
import java.time.Instant;

/** Transazione simulata, indipendente dal formato di uscita (ISO 8583 / ISO 20022). */
public record Tx(
        Kind kind,
        Customer customer,
        BigDecimal amount,
        String currency,
        String country,
        String merchantName,
        String city,
        String mcc,
        String entryMode,
        String deviceId,
        String ip,
        String ipCountry,
        String beneficiaryIban,
        String beneficiaryName,
        boolean sca,
        Instant credentialChangedAt,
        String label,
        Instant ts) {

    public enum Kind { CARD_POS, CARD_ECOM, ATM, SEPA }

    public boolean isFraud() {
        return label.startsWith("FRAUD");
    }

    public Tx withTs(Instant t) {
        return new Tx(kind, customer, amount, currency, country, merchantName, city, mcc, entryMode, deviceId, ip,
                ipCountry, beneficiaryIban, beneficiaryName, sca, credentialChangedAt, label, t);
    }
}
