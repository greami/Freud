package com.fraud.generator;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Popolazione deterministica (a parita' di seed) di clienti sintetici. */
final class Population {

    private final List<Customer> customers;
    private final long[] lastUsedMs;
    final int size;
    final long seed;

    Population(int size, long seed) {
        this.size = size;
        this.seed = seed;
        Random rnd = new Random(seed);
        List<Customer> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(create(i, rnd));
        }
        this.customers = List.copyOf(list);
        this.lastUsedMs = new long[size];
    }

    private static Customer create(int i, Random rnd) {
        String country = rnd.nextInt(100) < 92 ? "IT" : Catalog.OTHER_HOME.get(rnd.nextInt(Catalog.OTHER_HOME.size()));
        String name = Catalog.FIRST_NAMES.get(rnd.nextInt(Catalog.FIRST_NAMES.size())) + " "
                + Catalog.LAST_NAMES.get(rnd.nextInt(Catalog.LAST_NAMES.size()));
        int devices = 1 + rnd.nextInt(3);
        List<String> deviceIds = new ArrayList<>();
        for (int d = 0; d < devices; d++) {
            deviceIds.add("DEV-" + Long.toHexString(rnd.nextLong() & 0xFFFFFFFFL));
        }
        int from = 7 + rnd.nextInt(4);
        int to = 20 + rnd.nextInt(4);
        List<Integer> pos = distinct(rnd, Catalog.POS.size(), 4 + rnd.nextInt(3));
        List<Integer> ecom = distinct(rnd, Catalog.ONLINE.size(), 2 + rnd.nextInt(3));
        List<Customer.Contact> contacts = new ArrayList<>();
        int nContacts = 2 + rnd.nextInt(3);
        for (int c = 0; c < nContacts; c++) {
            String cc = rnd.nextInt(100) < 85 ? "IT" : "DE";
            contacts.add(new Customer.Contact(Iban.generate(cc, rnd),
                    Catalog.FIRST_NAMES.get(rnd.nextInt(Catalog.FIRST_NAMES.size())) + " "
                            + Catalog.LAST_NAMES.get(rnd.nextInt(Catalog.LAST_NAMES.size()))));
        }
        String bin = switch (rnd.nextInt(3)) {
            case 0 -> "453912";
            case 1 -> "541234";
            default -> "492174";
        };
        String pan = bin + "******" + String.format("%04d", rnd.nextInt(10000));
        String ip = (country.equals("IT") ? "151." : country.equals("FR") ? "90." : country.equals("DE") ? "84." : "88.")
                + (1 + rnd.nextInt(250)) + "." + rnd.nextInt(250) + "." + (1 + rnd.nextInt(250));
        return new Customer(String.format("CUST-%06d", i), name, Catalog.CITIES.get(rnd.nextInt(Catalog.CITIES.size())), country,
                Iban.generate(country.equals("IT") || country.equals("FR") || country.equals("DE") || country.equals("ES") ? country : "IT", rnd),
                pan,
                15 + 70 * rnd.nextDouble() * rnd.nextDouble() * 2,
                80 + 700 * rnd.nextDouble(),
                deviceIds, ip, from, to, pos, ecom, contacts);
    }

    private static List<Integer> distinct(Random rnd, int bound, int n) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < bound; i++) {
            all.add(i);
        }
        java.util.Collections.shuffle(all, rnd);
        return List.copyOf(all.subList(0, Math.min(n, bound)));
    }

    Customer any(Random rnd) {
        return customers.get(rnd.nextInt(size));
    }

    Customer get(int index) {
        return customers.get(index);
    }

    /**
     * Sceglie un cliente attivo in quest'ora che non abbia operato di recente (cooldown): evita che i clienti
     * leciti generino da soli velocity irrealistiche. Se non ne trova, ripiega su un cliente qualsiasi.
     */
    Customer pickForNormal(Random rnd, long nowMs, long cooldownMs, int romeHour) {
        for (int attempt = 0; attempt < 30; attempt++) {
            int idx = rnd.nextInt(size);
            Customer c = customers.get(idx);
            boolean active = c.activeAt(romeHour) || rnd.nextInt(100) < 3;
            if (active && nowMs - lastUsedMs[idx] >= cooldownMs) {
                lastUsedMs[idx] = nowMs;
                return c;
            }
        }
        int idx = rnd.nextInt(size);
        lastUsedMs[idx] = nowMs;
        return customers.get(idx);
    }
}
