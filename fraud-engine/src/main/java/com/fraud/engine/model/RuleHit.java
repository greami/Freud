package com.fraud.engine.model;

public record RuleHit(String rule, int severity, double weight, double contribution, String detail) {
}
