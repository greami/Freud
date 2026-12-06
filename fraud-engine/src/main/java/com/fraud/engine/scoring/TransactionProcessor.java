package com.fraud.engine.scoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.profile.ProfileService;
import com.fraud.engine.profile.ProfileSnapshot;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Pipeline di una transazione: profilo -> scoring -> persistenza -> aggiornamento profilo -> evento di decisione. */
@Service
public class TransactionProcessor {

    private static final Logger log = LoggerFactory.getLogger(TransactionProcessor.class);

    private final ProfileService profiles;
    private final ScoringService scoring;
    private final ResultStore store;
    private final KafkaTemplate<String, String> kafka;
    private final String decisionsTopic;
    private final MeterRegistry metrics;
    private final Timer latency;
    private final ObjectMapper mapper;

    public TransactionProcessor(ProfileService profiles, ScoringService scoring, ResultStore store,
                                KafkaTemplate<String, String> kafka, FraudProperties props, MeterRegistry metrics,
                                ObjectMapper mapper) {
        this.mapper = mapper;
        this.profiles = profiles;
        this.scoring = scoring;
        this.store = store;
        this.kafka = kafka;
        this.decisionsTopic = props.topics().decisions();
        this.metrics = metrics;
        this.latency = Timer.builder("fraud.scoring.latency").description("Tempo di scoring e persistenza").register(metrics);
    }

    public void process(Transaction t) {
        if (store.exists(t.id())) {
            metrics.counter("fraud.transactions.duplicates").increment();
            return;
        }
        long start = System.nanoTime();
        ProfileSnapshot profile = profiles.snapshot(t);
        ScoringService.Result result = scoring.score(t, profile);
        int ms = (int) ((System.nanoTime() - start) / 1_000_000);
        store.save(t, result, ms);
        profiles.update(t, result.decision());
        latency.record(System.nanoTime() - start, java.util.concurrent.TimeUnit.NANOSECONDS);

        metrics.counter("fraud.transactions", "decision", result.decision().name(), "channel", t.channel().name()).increment();
        publish(t, result);
    }

    private void publish(Transaction t, ScoringService.Result r) {
        try {
            String json = mapper.writeValueAsString(Map.of(
                    "transactionId", t.id(), "customerId", t.customerId(), "decision", r.decision().name(),
                    "score", r.score(), "rules", r.hits().stream().map(h -> h.rule()).toList()));
            kafka.send(decisionsTopic, t.customerId(), json);
        } catch (Exception e) {
            log.warn("Pubblicazione decisione fallita per {}: {}", t.id(), e.getMessage());
        }
    }
}
