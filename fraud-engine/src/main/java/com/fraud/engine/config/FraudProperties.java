package com.fraud.engine.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fraud")
public record FraudProperties(Topics topics, Thresholds thresholds, Security security) {

    public record Topics(String card, String sepa, String dlq, String decisions) {
    }

    public record Thresholds(int review, int decline, int correlationBonus) {
    }

    public record Security(String jwtSecret, int jwtTtlHours, boolean cookieSecure,
                           String adminPassword, String analystPassword) {
    }
}
