package com.fraud.engine.profile;

import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Decision;
import com.fraud.engine.model.Transaction;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Profilo comportamentale del cliente su Redis:
 * <ul>
 *   <li>prof:{c} (hash)  lastCountry, lastTs</li>
 *   <li>prof:{c}:stats:card|sepa (hash)  n, mean, m2 (Welford), max</li>
 *   <li>prof:{c}:hours (hash)  istogramma orario</li>
 *   <li>prof:{c}:countries|devices|bens (set)  elementi noti (aggiunti solo su transazioni APPROVE)</li>
 *   <li>prof:{c}:recent (zset)  ultime 24 h: "id|epochMs|amountEur|channel", usato da velocity e pattern</li>
 *   <li>ben:{iban}:senders (zset)  ordinanti distinti verso un beneficiario nelle ultime 24 h</li>
 * </ul>
 * Il consumo e' partizionato per customerId, quindi gli aggiornamenti per cliente sono seriali.
 */
@Service
public class ProfileService {

    static final Duration WINDOW = Duration.ofHours(24);
    private static final Duration TTL = Duration.ofDays(90);

    private final StringRedisTemplate redis;

    public ProfileService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public ProfileSnapshot snapshot(Transaction t) {
        String c = t.customerId();
        String key = "prof:" + c;
        Map<Object, Object> h = redis.opsForHash().entries(key);
        if (h.isEmpty() && Boolean.FALSE.equals(redis.hasKey(key + ":recent"))) {
            return withBeneficiary(ProfileSnapshot.empty(c), t);
        }
        Map<Object, Object> st = redis.opsForHash().entries(statsKey(key, t));
        long n = st.containsKey("n") ? Long.parseLong((String) st.get("n")) : 0;
        double mean = d(st.get("mean"));
        double m2 = d(st.get("m2"));
        double std = n > 1 ? Math.sqrt(m2 / (n - 1)) : 0;

        int[] hist = new int[24];
        redis.opsForHash().entries(key + ":hours")
                .forEach((k, v) -> hist[Integer.parseInt((String) k)] = Integer.parseInt((String) v));

        long from = t.timestamp().minus(WINDOW).toEpochMilli();
        Set<String> members = redis.opsForZSet().rangeByScore(key + ":recent", from, Double.POSITIVE_INFINITY);
        List<ProfileSnapshot.Recent> recent = members == null ? List.of() : members.stream().map(ProfileService::parseRecent).toList();

        ProfileSnapshot s = new ProfileSnapshot(c, n, mean, std, d(st.get("max")),
                (String) h.get("lastCountry"),
                h.get("lastTs") == null ? null : Instant.ofEpochMilli(Long.parseLong((String) h.get("lastTs"))),
                members(key + ":countries"), members(key + ":devices"), members(key + ":bens"), hist, recent, 0);
        return withBeneficiary(s, t);
    }

    private ProfileSnapshot withBeneficiary(ProfileSnapshot s, Transaction t) {
        if (t.beneficiaryIban() == null) {
            return s;
        }
        long from = t.timestamp().minus(WINDOW).toEpochMilli();
        Set<String> senders = redis.opsForZSet().rangeByScore("ben:" + t.beneficiaryIban() + ":senders", from, Double.POSITIVE_INFINITY);
        int others = 0;
        if (senders != null) {
            others = (int) senders.stream().filter(x -> !x.equals(t.customerId())).count();
        }
        return new ProfileSnapshot(s.customerId(), s.txCount(), s.mean(), s.std(), s.max(), s.lastCountry(), s.lastTs(),
                s.countries(), s.devices(), s.beneficiaries(), s.hourHistogram(), s.recent(), others);
    }

    /** Aggiorna il profilo dopo la decisione. I tentativi sono sempre contati per la velocity; il baseline (statistiche e insiemi noti) solo se APPROVE, per non contaminarlo con frodi. */
    public void update(Transaction t, Decision decision) {
        String key = "prof:" + t.customerId();
        long ts = t.timestamp().toEpochMilli();
        String member = t.id() + "|" + ts + "|" + t.amountEur().toPlainString() + "|" + t.channel();
        redis.opsForZSet().add(key + ":recent", member, ts);
        redis.opsForZSet().removeRangeByScore(key + ":recent", 0, t.timestamp().minus(WINDOW).toEpochMilli());
        if (t.beneficiaryIban() != null) {
            String bk = "ben:" + t.beneficiaryIban() + ":senders";
            redis.opsForZSet().add(bk, t.customerId(), ts);
            redis.opsForZSet().removeRangeByScore(bk, 0, t.timestamp().minus(WINDOW).toEpochMilli());
            redis.expire(bk, TTL);
        }
        if (decision == Decision.APPROVE) {
            updateBaseline(key, t);
        }
        redis.expire(key, TTL);
        redis.expire(key + ":recent", TTL);
    }

    private void updateBaseline(String key, Transaction t) {
        String sk = statsKey(key, t);
        Map<Object, Object> h = redis.opsForHash().entries(sk);
        long n = h.containsKey("n") ? Long.parseLong((String) h.get("n")) : 0;
        double mean = d(h.get("mean"));
        double m2 = d(h.get("m2"));
        double x = t.amountEur().doubleValue();
        n++;
        double delta = x - mean;
        mean += delta / n;
        m2 += delta * (x - mean);
        redis.opsForHash().putAll(sk, Map.of(
                "n", Long.toString(n), "mean", Double.toString(mean), "m2", Double.toString(m2),
                "max", Double.toString(Math.max(d(h.get("max")), x))));
        redis.expire(sk, TTL);
        redis.opsForHash().put(key, "lastTs", Long.toString(t.timestamp().toEpochMilli()));
        if (t.country() != null) {
            redis.opsForHash().put(key, "lastCountry", t.country());
            redis.opsForSet().add(key + ":countries", t.country());
        }
        if (t.deviceId() != null) {
            redis.opsForSet().add(key + ":devices", t.deviceId());
        }
        if (t.beneficiaryIban() != null) {
            redis.opsForSet().add(key + ":bens", t.beneficiaryIban());
        }
        int hour = t.timestamp().atZone(java.time.ZoneId.of("Europe/Rome")).getHour();
        redis.opsForHash().increment(key + ":hours", Integer.toString(hour), 1);
        for (String suffix : List.of(":hours", ":countries", ":devices", ":bens")) {
            redis.expire(key + suffix, TTL);
        }
    }

    /** Le statistiche d'importo sono separate per famiglia (carte vs bonifici): le scale sono molto diverse. */
    private static String statsKey(String key, Transaction t) {
        return key + ":stats:" + (t.channel().isCard() ? "card" : "sepa");
    }

    private Set<String> members(String key) {
        Set<String> s = redis.opsForSet().members(key);
        return s == null ? Set.of() : new HashSet<>(s);
    }

    private static ProfileSnapshot.Recent parseRecent(String m) {
        String[] p = m.split("\\|");
        return new ProfileSnapshot.Recent(p[0], Instant.ofEpochMilli(Long.parseLong(p[1])), Double.parseDouble(p[2]), Channel.valueOf(p[3]));
    }

    private static double d(Object o) {
        return o == null ? 0 : Double.parseDouble((String) o);
    }
}
