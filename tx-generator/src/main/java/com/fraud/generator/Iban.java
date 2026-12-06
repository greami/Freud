package com.fraud.generator;

import java.math.BigInteger;
import java.util.Map;
import java.util.Random;

/** Generatore di IBAN sintetici con check digit ISO 13616 (mod 97) corretti. */
public final class Iban {

    /** paese -> modello del BBAN: 'd' cifra, 'L' lettera maiuscola. */
    private static final Map<String, String> BBAN = Map.of(
            "IT", "Lddddddddddxxxxxxxxxxxx",
            "DE", "dddddddddddddddddd",
            "FR", "dddddddddddxxxxxxxxxxxx",
            "ES", "dddddddddddddddddddd",
            "NL", "LLLLdddddddddd",
            "GB", "LLLLdddddddddddddd",
            "LT", "dddddddddddddddd",
            "PT", "ddddddddddddddddddddd");

    private Iban() {
    }

    public static java.util.Set<String> countries() {
        return BBAN.keySet();
    }

    public static String generate(String country, Random rnd) {
        String pattern = BBAN.get(country);
        if (pattern == null) {
            throw new IllegalArgumentException("Paese IBAN non supportato: " + country);
        }
        StringBuilder bban = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            bban.append(switch (c) {
                case 'L' -> (char) ('A' + rnd.nextInt(26));
                case 'x' -> rnd.nextBoolean() ? (char) ('0' + rnd.nextInt(10)) : (char) ('A' + rnd.nextInt(26));
                default -> (char) ('0' + rnd.nextInt(10));
            });
        }
        return country + String.format("%02d", checkDigits(country, bban.toString())) + bban;
    }

    static int checkDigits(String country, String bban) {
        BigInteger n = toNumber(bban + country + "00");
        return 98 - n.mod(BigInteger.valueOf(97)).intValue();
    }

    public static boolean isValid(String iban) {
        String rearranged = iban.substring(4) + iban.substring(0, 4);
        return toNumber(rearranged).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    private static BigInteger toNumber(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            sb.append(Character.isLetter(c) ? Integer.toString(c - 'A' + 10) : String.valueOf(c));
        }
        return new BigInteger(sb.toString());
    }
}
