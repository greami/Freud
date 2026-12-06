package com.fraud.engine.api;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Report per la dashboard. Tutte le query sono relative a una finestra di {@code hours} ore sul tempo evento. */
@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final JdbcTemplate jdbc;

    public StatsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static Timestamp since(int hours) {
        return Timestamp.from(Instant.now().minus(Math.max(1, Math.min(hours, 24 * 30)), ChronoUnit.HOURS));
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(@RequestParam(defaultValue = "24") int hours) {
        Timestamp from = since(hours);
        Map<String, Object> out = new LinkedHashMap<>();

        Map<String, Object> totals = jdbc.queryForMap("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE decision='APPROVE') AS approved,
                       count(*) FILTER (WHERE decision='REVIEW') AS review,
                       count(*) FILTER (WHERE decision='DECLINE') AS declined,
                       coalesce(sum(amount_eur) FILTER (WHERE decision='DECLINE'),0) AS declined_amount,
                       coalesce(sum(amount_eur) FILTER (WHERE decision='REVIEW'),0) AS review_amount,
                       coalesce(sum(amount_eur),0) AS total_amount,
                       coalesce(avg(score),0) AS avg_score,
                       coalesce(percentile_cont(0.5) WITHIN GROUP (ORDER BY latency_ms),0) AS latency_p50,
                       coalesce(percentile_cont(0.99) WITHIN GROUP (ORDER BY latency_ms),0) AS latency_p99
                FROM transactions WHERE tx_time >= ?""", from);
        out.put("totals", totals);

        out.put("alertsByStatus", jdbc.queryForList(
                "SELECT status, count(*) AS count FROM alerts WHERE created_at >= ? GROUP BY status ORDER BY status", from));

        Map<String, Object> feedback = jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE status='CONFIRMED_FRAUD') AS confirmed,
                       count(*) FILTER (WHERE status='FALSE_POSITIVE') AS false_positive
                FROM alerts WHERE created_at >= ?""", from);
        long confirmed = ((Number) feedback.get("confirmed")).longValue();
        long fp = ((Number) feedback.get("false_positive")).longValue();
        long closed = confirmed + fp;
        Map<String, Object> analyst = new LinkedHashMap<>(feedback);
        analyst.put("precision", closed == 0 ? null : (double) confirmed / closed);
        analyst.put("falsePositiveRatio", closed == 0 ? null : (double) fp / closed);
        out.put("analystFeedback", analyst);

        // Valutazione contro l'etichetta del generatore (disponibile solo in ambiente di test).
        Map<String, Object> cm = jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE test_label LIKE 'FRAUD%' AND decision<>'APPROVE') AS tp,
                       count(*) FILTER (WHERE test_label LIKE 'FRAUD%' AND decision='APPROVE') AS fn,
                       count(*) FILTER (WHERE test_label NOT LIKE 'FRAUD%' AND decision<>'APPROVE') AS fp,
                       count(*) FILTER (WHERE test_label NOT LIKE 'FRAUD%' AND decision='APPROVE') AS tn
                FROM transactions WHERE tx_time >= ? AND test_label IS NOT NULL""", from);
        long tp = ((Number) cm.get("tp")).longValue();
        long fn = ((Number) cm.get("fn")).longValue();
        long fpc = ((Number) cm.get("fp")).longValue();
        Map<String, Object> eval = new LinkedHashMap<>(cm);
        eval.put("precision", tp + fpc == 0 ? null : (double) tp / (tp + fpc));
        eval.put("recall", tp + fn == 0 ? null : (double) tp / (tp + fn));
        out.put("groundTruth", eval);
        return out;
    }

    @GetMapping("/timeseries")
    public List<Map<String, Object>> timeseries(@RequestParam(defaultValue = "1") int hours) {
        String unit = hours <= 3 ? "minute" : "hour";
        return jdbc.queryForList("SELECT date_trunc('" + unit + "', tx_time) AS bucket,"
                + " count(*) FILTER (WHERE decision='APPROVE') AS approve,"
                + " count(*) FILTER (WHERE decision='REVIEW') AS review,"
                + " count(*) FILTER (WHERE decision='DECLINE') AS decline"
                + " FROM transactions WHERE tx_time >= ? GROUP BY 1 ORDER BY 1", since(hours));
    }

    @GetMapping("/rules")
    public List<Map<String, Object>> rules(@RequestParam(defaultValue = "24") int hours) {
        return jdbc.queryForList("""
                SELECT h.rule, count(*) AS count, round(avg(h.severity)::numeric,1) AS avg_severity
                FROM rule_hit h JOIN transactions t ON t.id = h.transaction_id
                WHERE t.tx_time >= ? GROUP BY h.rule ORDER BY count DESC LIMIT 15""", since(hours));
    }

    @GetMapping("/channels")
    public List<Map<String, Object>> channels(@RequestParam(defaultValue = "24") int hours) {
        return jdbc.queryForList("""
                SELECT channel, count(*) AS total,
                       count(*) FILTER (WHERE decision<>'APPROVE') AS flagged
                FROM transactions WHERE tx_time >= ? GROUP BY channel ORDER BY channel""", since(hours));
    }

    @GetMapping("/scenarios")
    public List<Map<String, Object>> scenarios(@RequestParam(defaultValue = "24") int hours) {
        return jdbc.queryForList("""
                SELECT test_label AS scenario, count(*) AS total,
                       count(*) FILTER (WHERE decision<>'APPROVE') AS flagged,
                       count(*) FILTER (WHERE decision='DECLINE') AS declined
                FROM transactions WHERE tx_time >= ? AND test_label IS NOT NULL
                GROUP BY test_label ORDER BY test_label""", since(hours));
    }
}
