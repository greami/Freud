package com.fraud.engine.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "rule_config")
public class RuleConfigEntity {
    @Id
    public String code;
    public String description;
    public boolean enabled;
    public double weight;
    public double threshold1;
    public double threshold2;
}
