package com.fraud.engine.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "alerts")
public class AlertEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "transaction_id")
    public String transactionId;
    @Column(name = "customer_id")
    public String customerId;
    public String status;
    public String decision;
    public int score;
    @Column(name = "amount_eur")
    public BigDecimal amountEur;
    @Column(name = "created_at")
    public Instant createdAt;
    @Column(name = "updated_at")
    public Instant updatedAt;
    @Column(name = "assigned_to")
    public String assignedTo;
    @Column(name = "resolved_by")
    public String resolvedBy;
    public String note;
}
