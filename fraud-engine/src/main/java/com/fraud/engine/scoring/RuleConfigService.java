package com.fraud.engine.scoring;

import com.fraud.engine.persistence.Repositories.RuleConfigRepository;
import com.fraud.engine.persistence.RuleConfigEntity;
import com.fraud.engine.rules.FraudRule;
import jakarta.annotation.PostConstruct;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/** Configurazione delle regole (peso, soglie, on/off) letta da Postgres e ricaricata a caldo, senza redeploy. */
@Service
public class RuleConfigService {

    private final RuleConfigRepository repo;
    private volatile Map<String, RuleConfigEntity> cache = Map.of();

    public RuleConfigService(RuleConfigRepository repo) {
        this.repo = repo;
    }

    @PostConstruct
    @Scheduled(fixedDelay = 10_000)
    public void refresh() {
        Map<String, RuleConfigEntity> m = new HashMap<>();
        repo.findAll().forEach(e -> m.put(e.code, e));
        cache = m;
    }

    /** @return i parametri se la regola e' attiva, altrimenti {@code null}. */
    public FraudRule.Params activeParams(String code) {
        RuleConfigEntity e = cache.get(code);
        return e == null || !e.enabled ? null : new FraudRule.Params(e.weight, e.threshold1, e.threshold2);
    }
}
