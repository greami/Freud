package com.fraud.engine.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "transactions")
public class TransactionEntity {
    @Id
    public String id;
    public String channel;
    @Column(name = "source_format")
    public String sourceFormat;
    @Column(name = "customer_id")
    public String customerId;
    @Column(name = "masked_pan")
    public String maskedPan;
    public BigDecimal amount;
    @Column(name = "amount_eur")
    public BigDecimal amountEur;
    public String currency;
    public String country;
    @Column(name = "merchant_name")
    public String merchantName;
    public String mcc;
    @Column(name = "beneficiary_iban")
    public String beneficiaryIban;
    @Column(name = "beneficiary_name")
    public String beneficiaryName;
    @Column(name = "device_id")
    public String deviceId;
    @Column(name = "ip_address")
    public String ipAddress;
    @Column(name = "tx_time")
    public Instant txTime;
    @Column(name = "processed_at")
    public Instant processedAt;
    @Column(name = "latency_ms")
    public int latencyMs;
    public int score;
    public String decision;
    @Column(name = "test_label")
    public String testLabel;
}
