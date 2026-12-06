package com.fraud.engine.rules;

import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.profile.ProfileSnapshot;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Catalogo delle regole antifrode. Ognuna restituisce severita' 0-100; il peso e le soglie arrivano da rule_config. */
public final class Rules {

    private static final ZoneId ROME = ZoneId.of("Europe/Rome");

    private Rules() {
    }

    private static boolean isRound(double amount, double min) {
        return amount >= min && Math.abs(amount % 100) < 0.005;
    }

    private static boolean inBand(double amount, double threshold) {
        return amount >= 0.85 * threshold && amount < threshold;
    }

    @Component
    public static class Velocity implements FraudRule {
        public String code() {
            return "VELOCITY";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            long n10 = p.countRecent(t.timestamp(), Duration.ofMinutes(10), r -> true) + 1;
            long n60 = p.countRecent(t.timestamp(), Duration.ofHours(1), r -> true) + 1;
            double sev = -1;
            String detail = null;
            if (n10 >= c.t1()) {
                sev = 40 + 12 * (n10 - c.t1());
                detail = n10 + " transazioni in 10 minuti (soglia " + (int) c.t1() + ")";
            }
            if (n60 >= c.t2()) {
                double s = 40 + 5 * (n60 - c.t2());
                if (s > sev) {
                    sev = s;
                    detail = n60 + " transazioni in 1 ora (soglia " + (int) c.t2() + ")";
                }
            }
            return detail == null ? null : Signal.of(sev, detail);
        }
    }

    @Component
    public static class CardTesting implements FraudRule {
        public String code() {
            return "CARD_TESTING";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            if (t.channel() != Channel.CARD_ECOM || t.amountEur().doubleValue() > 2.0) {
                return null;
            }
            long n = p.countRecent(t.timestamp(), Duration.ofMinutes(10),
                    r -> r.channel() == Channel.CARD_ECOM && r.amountEur() <= 2.0) + 1;
            return n >= c.t1() ? Signal.of(50 + 10 * (n - c.t1()), n + " micro-importi e-commerce (<= 2 EUR) in 10 minuti") : null;
        }
    }

    @Component
    public static class AmountAnomaly implements FraudRule {
        public String code() {
            return "AMOUNT_ANOMALY";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            double amt = t.amountEur().doubleValue();
            if (amt < 50) {
                return null;
            }
            if (p.txCount() < 5) {
                return amt > 1000 ? Signal.of(30, "Importo " + amt + " EUR elevato per cliente senza storico sufficiente") : null;
            }
            double sigma = Math.max(p.std(), 0.25 * p.mean());
            double z = (amt - p.mean()) / sigma;
            double sev = -1;
            String detail = null;
            if (z >= c.t1()) {
                sev = 40 + 15 * (z - c.t1());
                detail = String.format("Importo %.2f EUR, z-score %.1f (media %.2f, dev.std %.2f)", amt, z, p.mean(), p.std());
            }
            if (p.max() > 0 && amt > c.t2() * p.max()) {
                if (sev < 60) {
                    sev = 60;
                }
                detail = String.format("Importo %.2f EUR > %.0fx il massimo storico (%.2f)", amt, c.t2(), p.max());
            }
            return detail == null ? null : Signal.of(sev, detail);
        }
    }

    @Component
    public static class ImpossibleTravel implements FraudRule {
        public String code() {
            return "IMPOSSIBLE_TRAVEL";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            if (p.lastCountry() == null || p.lastTs() == null || t.country() == null || p.lastCountry().equals(t.country())) {
                return null;
            }
            double km = Geo.distanceKm(p.lastCountry(), t.country());
            if (km < 300) {
                return null;
            }
            double hours = Math.max(Duration.between(p.lastTs(), t.timestamp()).toSeconds() / 3600.0, 1.0 / 60);
            double speed = km / hours;
            if (speed <= c.t1()) {
                return null;
            }
            return Signal.of(70 + Math.min(30, 10 * speed / c.t1()),
                    String.format("%s -> %s (%.0f km) in %.1f min = %.0f km/h", p.lastCountry(), t.country(), km, hours * 60, speed));
        }
    }

    @Component
    public static class HighRiskCountry implements FraudRule {
        public String code() {
            return "HIGH_RISK_COUNTRY";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            List<String> hits = new ArrayList<>();
            if (t.country() != null && Geo.HIGH_RISK_COUNTRIES.contains(t.country()) && !p.countries().contains(t.country())) {
                hits.add(t.country() + " (transazione)");
            }
            String bc = t.beneficiaryCountry();
            if (bc != null && Geo.HIGH_RISK_COUNTRIES.contains(bc) && !p.beneficiaries().contains(t.beneficiaryIban())) {
                hits.add(bc + " (beneficiario)");
            }
            return hits.isEmpty() ? null : Signal.of(60, "Paese a rischio non abituale: " + String.join(", ", hits));
        }
    }

    @Component
    public static class HighRiskMcc implements FraudRule {
        public String code() {
            return "HIGH_RISK_MCC";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            if (t.mcc() == null || !Geo.HIGH_RISK_MCC.contains(t.mcc())) {
                return null;
            }
            boolean big = t.amountEur().doubleValue() > c.t1();
            return Signal.of(big ? 60 : 35, "MCC a rischio " + t.mcc() + (big ? " con importo > " + (int) c.t1() + " EUR" : ""));
        }
    }

    @Component
    public static class NewDeviceIp implements FraudRule {
        public String code() {
            return "NEW_DEVICE_IP";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            if (t.channel() != Channel.CARD_ECOM && t.channel() != Channel.SEPA_CREDIT_TRANSFER) {
                return null;
            }
            double sev = 0;
            List<String> why = new ArrayList<>();
            if (t.deviceId() != null && !p.devices().contains(t.deviceId())) {
                sev += p.txCount() >= 3 ? 35 : 15;
                why.add("device mai visto " + t.deviceId());
            }
            if (Geo.isAnonymizerIp(t.ipAddress())) {
                sev += 40;
                why.add("IP proxy/Tor " + t.ipAddress());
            }
            return sev > 0 ? Signal.of(sev, String.join("; ", why)) : null;
        }
    }

    @Component
    public static class NightUnusualHour implements FraudRule {
        public String code() {
            return "NIGHT_UNUSUAL_HOUR";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            int hour = t.timestamp().atZone(ROME).getHour();
            if (hour > 5) {
                return null;
            }
            int total = 0;
            for (int h : p.hourHistogram()) {
                total += h;
            }
            if (total < 10) {
                return null;
            }
            double share = 100.0 * p.hourHistogram()[hour] / total;
            return share < c.t1() ? Signal.of(30, String.format("Ora %02d:xx usata solo nel %.1f%% delle operazioni storiche", hour, share)) : null;
        }
    }

    @Component
    public static class NewBeneficiaryHigh implements FraudRule {
        public String code() {
            return "NEW_BENEFICIARY_HIGH";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            if (t.channel() != Channel.SEPA_CREDIT_TRANSFER || p.beneficiaries().contains(t.beneficiaryIban())) {
                return null;
            }
            double amt = t.amountEur().doubleValue();
            if (amt < c.t1()) {
                return null;
            }
            double sev = 45 + 10 * Math.log(amt / c.t1()) / Math.log(2);
            return Signal.of(sev, String.format("Nuovo beneficiario %s con importo %.2f EUR", t.beneficiaryIban(), amt));
        }
    }

    @Component
    public static class MulePattern implements FraudRule {
        public String code() {
            return "MULE_PATTERN";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            if (t.channel() != Channel.SEPA_CREDIT_TRANSFER) {
                return null;
            }
            int senders = p.beneficiarySenders() + 1;
            return senders >= c.t1()
                    ? Signal.of(55 + 10 * (senders - c.t1()), senders + " ordinanti distinti verso " + t.beneficiaryIban() + " nelle ultime 24 h")
                    : null;
        }
    }

    @Component
    public static class Structuring implements FraudRule {
        public String code() {
            return "STRUCTURING";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            double amt = t.amountEur().doubleValue();
            if (t.channel() != Channel.SEPA_CREDIT_TRANSFER || !inBand(amt, c.t1())) {
                return null;
            }
            long n = p.countRecent(t.timestamp(), Duration.ofHours(24),
                    r -> r.channel() == Channel.SEPA_CREDIT_TRANSFER && inBand(r.amountEur(), c.t1())) + 1;
            return n >= c.t2()
                    ? Signal.of(70 + 5 * (n - c.t2()), n + " bonifici tra " + (int) (0.85 * c.t1()) + " e " + (int) c.t1() + " EUR in 24 h (frazionamento)")
                    : null;
        }
    }

    @Component
    public static class AccountTakeover implements FraudRule {
        public String code() {
            return "ACCOUNT_TAKEOVER";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            Instant changed = t.credentialChangedAt();
            if (t.channel() != Channel.SEPA_CREDIT_TRANSFER || changed == null || changed.isAfter(t.timestamp())
                    || Duration.between(changed, t.timestamp()).toHours() > c.t1()) {
                return null;
            }
            double extras = 0;
            List<String> why = new ArrayList<>();
            if (!p.beneficiaries().contains(t.beneficiaryIban())) {
                extras += 25;
                why.add("nuovo beneficiario");
            }
            if (t.deviceId() != null && !p.devices().contains(t.deviceId())) {
                extras += 15;
                why.add("device nuovo");
            }
            double amt = t.amountEur().doubleValue();
            if (amt >= 1000 || (p.txCount() >= 3 && amt >= 3 * p.mean())) {
                extras += 20;
                why.add("importo elevato " + amt + " EUR");
            }
            return extras == 0 ? null
                    : Signal.of(40 + extras, "Credenziali cambiate " + Duration.between(changed, t.timestamp()).toMinutes() + " min prima + " + String.join(", ", why));
        }
    }

    @Component
    public static class RoundAmountDrain implements FraudRule {
        public String code() {
            return "ROUND_AMOUNT_DRAIN";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            double amt = t.amountEur().doubleValue();
            if ((t.channel() != Channel.ATM && t.channel() != Channel.SEPA_CREDIT_TRANSFER) || !isRound(amt, c.t1())) {
                return null;
            }
            long n = p.countRecent(t.timestamp(), Duration.ofHours(24),
                    r -> (r.channel() == Channel.ATM || r.channel() == Channel.SEPA_CREDIT_TRANSFER) && isRound(r.amountEur(), c.t1())) + 1;
            return n >= c.t2() ? Signal.of(55 + 10 * (n - c.t2()), n + " operazioni per importi tondi >= " + (int) c.t1() + " EUR in 24 h") : null;
        }
    }

    @Component
    public static class CnpNoSca implements FraudRule {
        public String code() {
            return "CNP_NO_3DS";
        }

        public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
            return t.channel() == Channel.CARD_ECOM && !t.scaApplied() && t.amountEur().doubleValue() >= c.t1()
                    ? Signal.of(30, "E-commerce di " + t.amountEur() + " EUR senza autenticazione forte (3DS)")
                    : null;
        }
    }
}
