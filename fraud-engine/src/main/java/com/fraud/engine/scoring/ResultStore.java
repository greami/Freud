package com.fraud.engine.scoring;

import com.fraud.engine.model.Decision;
import com.fraud.engine.model.RuleHit;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.persistence.AlertEntity;
import com.fraud.engine.persistence.Repositories.AlertRepository;
import com.fraud.engine.persistence.Repositories.RuleHitRepository;
import com.fraud.engine.persistence.Repositories.TransactionRepository;
import com.fraud.engine.persistence.RuleHitEntity;
import com.fraud.engine.persistence.TransactionEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class ResultStore {

    private final TransactionRepository transactions;
    private final RuleHitRepository hits;
    private final AlertRepository alerts;

    public ResultStore(TransactionRepository transactions, RuleHitRepository hits, AlertRepository alerts) {
        this.transactions = transactions;
        this.hits = hits;
        this.alerts = alerts;
    }

    public boolean exists(String id) {
        return transactions.existsById(id);
    }

    /** Salva transazione, motivazioni ed eventuale alert in un'unica transazione DB. */
    @Transactional
    public void save(Transaction t, ScoringService.Result r, int latencyMs) {
        TransactionEntity e = new TransactionEntity();
        e.id = t.id();
        e.channel = t.channel().name();
        e.sourceFormat = t.sourceFormat();
        e.customerId = t.customerId();
        e.maskedPan = t.maskedPan();
        e.amount = t.amount();
        e.amountEur = t.amountEur();
        e.currency = t.currency();
        e.country = t.country();
        e.merchantName = t.merchantName();
        e.mcc = t.mcc();
        e.beneficiaryIban = t.beneficiaryIban();
        e.beneficiaryName = t.beneficiaryName();
        e.deviceId = t.deviceId();
        e.ipAddress = t.ipAddress();
        e.txTime = t.timestamp();
        e.processedAt = Instant.now();
        e.latencyMs = latencyMs;
        e.score = r.score();
        e.decision = r.decision().name();
        e.testLabel = t.testLabel();
        transactions.save(e);

        List<RuleHitEntity> hitEntities = r.hits().stream().map(h -> toEntity(t.id(), h)).toList();
        hits.saveAll(hitEntities);

        if (r.decision() != Decision.APPROVE) {
            AlertEntity a = new AlertEntity();
            a.transactionId = t.id();
            a.customerId = t.customerId();
            a.status = "NEW";
            a.decision = r.decision().name();
            a.score = r.score();
            a.amountEur = t.amountEur();
            a.createdAt = a.updatedAt = Instant.now();
            alerts.save(a);
        }
    }

    private static RuleHitEntity toEntity(String txId, RuleHit h) {
        RuleHitEntity e = new RuleHitEntity();
        e.transactionId = txId;
        e.rule = h.rule();
        e.severity = h.severity();
        e.weight = h.weight();
        e.contribution = h.contribution();
        e.detail = h.detail() != null && h.detail().length() > 500 ? h.detail().substring(0, 500) : h.detail();
        return e;
    }
}
