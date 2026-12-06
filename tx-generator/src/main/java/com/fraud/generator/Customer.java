package com.fraud.generator;

import java.util.List;

/** Un cliente sintetico con abitudini stabili: e' cio' che permette di distinguere "normale" da "anomalo". */
public record Customer(
        String id,
        String name,
        String city,
        String homeCountry,
        String iban,
        String maskedPan,
        double avgCard,
        double avgSepa,
        List<String> devices,
        String homeIp,
        int activeFromHour,
        int activeToHour,
        List<Integer> favoritePos,
        List<Integer> favoriteEcom,
        List<Contact> contacts) {

    public record Contact(String iban, String name) {
    }

    public boolean activeAt(int hour) {
        return hour >= activeFromHour && hour <= activeToHour;
    }
}
