package com.fraud.engine.rules;

import com.fraud.engine.model.Transaction;
import com.fraud.engine.profile.ProfileSnapshot;

public interface FraudRule {

    String code();

    /** @return il segnale (severita' 0-100 e motivazione) oppure {@code null} se la regola non scatta. */
    Signal evaluate(Transaction t, ProfileSnapshot p, Params cfg);

    record Signal(int severity, String detail) {
        public static Signal of(double severity, String detail) {
            return new Signal((int) Math.max(0, Math.min(100, Math.round(severity))), detail);
        }
    }

    record Params(double weight, double t1, double t2) {
    }
}
