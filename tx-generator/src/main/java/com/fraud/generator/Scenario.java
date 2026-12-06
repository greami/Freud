package com.fraud.generator;

import java.util.Arrays;
import java.util.List;

/** Scenari di frode simulati, con il relativo peso di selezione. */
public enum Scenario {
    CARD_TESTING(20),
    CLONED_CARD_TRAVEL(20),
    ECOM_NEW_DEVICE(20),
    ACCOUNT_TAKEOVER(15),
    MULE_NETWORK(10),
    STRUCTURING(7),
    ATM_CASHOUT(8);

    public final int weight;

    Scenario(int weight) {
        this.weight = weight;
    }

    public static List<String> names() {
        return Arrays.stream(values()).map(Enum::name).toList();
    }
}
