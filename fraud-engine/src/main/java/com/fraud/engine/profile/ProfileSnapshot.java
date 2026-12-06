package com.fraud.engine.profile;

import com.fraud.engine.model.Channel;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Vista del profilo del cliente PRIMA della transazione corrente (la transazione non e' inclusa). */
public record ProfileSnapshot(
        String customerId,
        long txCount,
        double mean,
        double std,
        double max,
        String lastCountry,
        Instant lastTs,
        Set<String> countries,
        Set<String> devices,
        Set<String> beneficiaries,
        int[] hourHistogram,
        List<Recent> recent,
        int beneficiarySenders) {

    public record Recent(String id, Instant ts, double amountEur, Channel channel) {
    }

    public static ProfileSnapshot empty(String customerId) {
        return new ProfileSnapshot(customerId, 0, 0, 0, 0, null, null, Set.of(), Set.of(), Set.of(),
                new int[24], List.of(), 0);
    }

    /** Transazioni precedenti nella finestra, relativa a {@code now} (tempo evento), che soddisfano il filtro. */
    public long countRecent(Instant now, Duration window, Predicate<Recent> filter) {
        Instant from = now.minus(window);
        return recent.stream().filter(r -> !r.ts().isBefore(from) && !r.ts().isAfter(now)).filter(filter).count();
    }
}
