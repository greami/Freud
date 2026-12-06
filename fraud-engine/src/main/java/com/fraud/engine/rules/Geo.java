package com.fraud.engine.rules;

import java.util.Map;
import java.util.Set;

/** Dati geografici statici: centroidi dei paesi (lat, lon) e liste di rischio indicative. */
public final class Geo {

    public static final Set<String> HIGH_RISK_COUNTRIES = Set.of("KP", "IR", "SY", "NG", "RU", "BY", "MM", "VE", "AF", "YE");
    public static final Set<String> HIGH_RISK_MCC = Set.of("7995", "6051", "5947", "4829", "7801");
    public static final Set<String> ANONYMIZER_IP_PREFIXES = Set.of("185.220.", "45.153.", "198.98.", "171.25.");

    private static final Map<String, double[]> CENTROIDS = Map.ofEntries(
            Map.entry("IT", new double[]{42.5, 12.5}), Map.entry("FR", new double[]{46.6, 2.4}),
            Map.entry("DE", new double[]{51.1, 10.4}), Map.entry("ES", new double[]{40.2, -3.7}),
            Map.entry("GB", new double[]{54.0, -2.5}), Map.entry("NL", new double[]{52.2, 5.3}),
            Map.entry("CH", new double[]{46.8, 8.2}), Map.entry("AT", new double[]{47.5, 14.5}),
            Map.entry("PT", new double[]{39.6, -8.0}), Map.entry("GR", new double[]{39.0, 22.0}),
            Map.entry("PL", new double[]{52.0, 19.1}), Map.entry("RO", new double[]{45.9, 25.0}),
            Map.entry("US", new double[]{39.8, -98.6}), Map.entry("BR", new double[]{-10.8, -52.9}),
            Map.entry("CN", new double[]{35.0, 103.8}), Map.entry("JP", new double[]{36.2, 138.2}),
            Map.entry("AU", new double[]{-25.7, 134.5}), Map.entry("NG", new double[]{9.1, 8.7}),
            Map.entry("RU", new double[]{61.5, 105.3}), Map.entry("AE", new double[]{24.3, 54.3}),
            Map.entry("TR", new double[]{39.0, 35.2}), Map.entry("IN", new double[]{22.0, 79.0}),
            Map.entry("MX", new double[]{23.6, -102.6}), Map.entry("ZA", new double[]{-29.0, 24.0}),
            Map.entry("KP", new double[]{40.3, 127.5}), Map.entry("IR", new double[]{32.4, 53.7}));

    private Geo() {
    }

    /** Distanza in km (haversine) tra i centroidi, o -1 se un paese non e' noto. */
    public static double distanceKm(String c1, String c2) {
        double[] a = CENTROIDS.get(c1);
        double[] b = CENTROIDS.get(c2);
        if (a == null || b == null) {
            return -1;
        }
        double dLat = Math.toRadians(b[0] - a[0]);
        double dLon = Math.toRadians(b[1] - a[1]);
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(a[0])) * Math.cos(Math.toRadians(b[0])) * Math.pow(Math.sin(dLon / 2), 2);
        return 6371 * 2 * Math.asin(Math.sqrt(h));
    }

    public static boolean isAnonymizerIp(String ip) {
        return ip != null && ANONYMIZER_IP_PREFIXES.stream().anyMatch(ip::startsWith);
    }
}
