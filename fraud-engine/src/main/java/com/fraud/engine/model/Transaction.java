package com.fraud.engine.model;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Modello canonico indipendente dal formato di origine (ISO 8583 / ISO 20022).
 * {@code testLabel} arriva solo dal generatore e non e' mai usato dalle regole: serve a valutare il motore.
 */
public record Transaction(
        String id,
        Channel channel,
        String sourceFormat,
        String customerId,
        String maskedPan,
        BigDecimal amount,
        BigDecimal amountEur,
        String currency,
        String country,
        String merchantName,
        String mcc,
        String terminalId,
        String deviceId,
        String ipAddress,
        String beneficiaryIban,
        String beneficiaryName,
        boolean scaApplied,
        Instant timestamp,
        Instant credentialChangedAt,
        String testLabel) {

    public String beneficiaryCountry() {
        return beneficiaryIban != null && beneficiaryIban.length() >= 2 ? beneficiaryIban.substring(0, 2) : null;
    }
}
