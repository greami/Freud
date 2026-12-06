package com.fraud.engine.model;

public enum Channel {
    CARD_POS, CARD_ECOM, ATM, SEPA_CREDIT_TRANSFER;

    public boolean isCard() {
        return this != SEPA_CREDIT_TRANSFER;
    }
}
