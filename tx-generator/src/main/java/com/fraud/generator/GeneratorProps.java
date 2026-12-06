package com.fraud.generator;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "generator")
public record GeneratorProps(
        boolean autostart,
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
        List<String> scenarios,
        String topicCard,
        String topicSepa) {

    public Settings toSettings() {
        return new Settings(fraudPercentage, tps, totalCount, customers, cardPercentage, anomalyPercentage,
                warmupPerCustomer, warmupTps, cooldownSeconds, seed, scenarios == null ? List.of() : scenarios);
    }
}
