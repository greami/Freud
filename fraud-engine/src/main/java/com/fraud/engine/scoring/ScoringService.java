package com.fraud.engine.scoring;

import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.model.Decision;
import com.fraud.engine.model.RuleHit;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.profile.ProfileSnapshot;
import com.fraud.engine.rules.FraudRule;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Calcolo del punteggio:
 * <ol>
 *   <li>blacklist -> DECLINE immediato (score 100)</li>
 *   <li>contributo di ogni regola = severita' x peso; score = somma limitata a 100</li>
 *   <li>bonus di correlazione se >= 2 regole "forti" (severita' >= 50 e contributo >= 25) scattano insieme</li>
 *   <li>whitelist dimezza lo score</li>
 *   <li>soglie: &lt; review = APPROVE, &lt; decline = REVIEW, altrimenti DECLINE</li>
 * </ol>
 */
@Service
public class ScoringService {

    public record Result(int score, Decision decision, List<RuleHit> hits) {
    }

    private final List<FraudRule> rules;
    private final RuleConfigService configs;
    private final ListService lists;
    private final FraudProperties.Thresholds thresholds;

    public ScoringService(List<FraudRule> rules, RuleConfigService configs, ListService lists, FraudProperties props) {
        this.rules = rules;
        this.configs = configs;
        this.lists = lists;
        this.thresholds = props.thresholds();
    }

    public Result score(Transaction t, ProfileSnapshot profile) {
        List<RuleHit> hits = new ArrayList<>();

        String black = lists.blacklisted(t);
        if (black != null) {
            hits.add(new RuleHit("BLACKLIST", 100, 1.0, 100, "Presente in blacklist: " + black));
            return new Result(100, Decision.DECLINE, hits);
        }

        double raw = 0;
        int strong = 0;
        for (FraudRule rule : rules) {
            FraudRule.Params params = configs.activeParams(rule.code());
            if (params == null) {
                continue;
            }
            FraudRule.Signal s = rule.evaluate(t, profile, params);
            if (s == null || s.severity() <= 0) {
                continue;
            }
            double contribution = s.severity() * params.weight();
            hits.add(new RuleHit(rule.code(), s.severity(), params.weight(), round1(contribution), s.detail()));
            raw += contribution;
            if (s.severity() >= 50 && contribution >= 25) {
                strong++;
            }
        }
        if (strong >= 2) {
            raw += thresholds.correlationBonus();
            hits.add(new RuleHit("CORRELATION_BONUS", 0, 1.0, thresholds.correlationBonus(),
                    strong + " regole forti scattate insieme"));
        }
        String white = lists.whitelisted(t);
        if (white != null) {
            raw *= 0.5;
            hits.add(new RuleHit("WHITELIST", 0, 0.5, 0, "Presente in whitelist (score dimezzato): " + white));
        }
        int score = (int) Math.min(100, Math.round(raw));
        return new Result(score, decide(score), hits);
    }

    public Decision decide(int score) {
        if (score >= thresholds.decline()) {
            return Decision.DECLINE;
        }
        return score >= thresholds.review() ? Decision.REVIEW : Decision.APPROVE;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
