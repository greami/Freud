package com.fraud.generator;

import java.util.List;

/** Parametri di simulazione modificabili a runtime. Lista scenari vuota = tutti gli scenari di frode. */
public record Settings(
        double fraudPercentage,
        double tps,
        long totalCount,
        int customers,
        double cardPercentage,
        double anomalyPercentage,
        int warmupPerCustomer,
        double warmupTps,
        int cooldownSeconds,
        long seed,
        List<String> scenarios) {

    /** Aggiornamento parziale: i campi null restano invariati. */
    public record Patch(Double fraudPercentage, Double tps, Long totalCount, Integer customers, Double cardPercentage,
                        Double anomalyPercentage, Integer warmupPerCustomer, Double warmupTps, Integer cooldownSeconds,
                        Long seed, List<String> scenarios) {
    }

    public Settings apply(Patch p) {
        Settings s = new Settings(
                p.fraudPercentage() != null ? p.fraudPercentage() : fraudPercentage,
                p.tps() != null ? p.tps() : tps,
                p.totalCount() != null ? p.totalCount() : totalCount,
                p.customers() != null ? p.customers() : customers,
                p.cardPercentage() != null ? p.cardPercentage() : cardPercentage,
                p.anomalyPercentage() != null ? p.anomalyPercentage() : anomalyPercentage,
                p.warmupPerCustomer() != null ? p.warmupPerCustomer() : warmupPerCustomer,
                p.warmupTps() != null ? p.warmupTps() : warmupTps,
                p.cooldownSeconds() != null ? p.cooldownSeconds() : cooldownSeconds,
                p.seed() != null ? p.seed() : seed,
                p.scenarios() != null ? p.scenarios() : scenarios);
        s.validate();
        return s;
    }

    public void validate() {
        check(fraudPercentage >= 0 && fraudPercentage <= 100, "fraudPercentage deve essere tra 0 e 100");
        check(tps > 0 && tps <= 20000, "tps deve essere tra 0 (escluso) e 20000");
        check(totalCount >= 0, "totalCount deve essere >= 0 (0 = infinito)");
        check(customers >= 10 && customers <= 200000, "customers deve essere tra 10 e 200000");
        check(cardPercentage >= 0 && cardPercentage <= 100, "cardPercentage deve essere tra 0 e 100");
        check(anomalyPercentage >= 0 && anomalyPercentage <= 100, "anomalyPercentage deve essere tra 0 e 100");
        check(warmupPerCustomer >= 0 && warmupPerCustomer <= 200, "warmupPerCustomer deve essere tra 0 e 200");
        check(warmupTps > 0 && warmupTps <= 20000, "warmupTps non valido");
        check(cooldownSeconds >= 0, "cooldownSeconds deve essere >= 0");
        for (String sc : scenarios) {
            check(Scenario.names().contains(sc), "Scenario sconosciuto: " + sc + " (validi: " + Scenario.names() + ")");
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new IllegalArgumentException(message);
        }
    }
}
