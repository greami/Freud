package com.fraud.generator;

import com.fraud.generator.Catalog.ForeignSpot;
import com.fraud.generator.Catalog.OnlineMerchant;
import com.fraud.generator.Catalog.PosMerchant;
import com.fraud.generator.Tx.Kind;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Costruisce transazioni lecite (con storico, anomalie "innocue") e scenari di frode realistici. */
final class TxFactory {

    /** Transazione da emettere dopo delayMs (tempo reale); il timestamp di evento e' gia' dentro Tx. */
    record Step(long delayMs, Tx tx) {
    }

    static final ZoneId ROME = ZoneId.of("Europe/Rome");
    private static final String[] ANON_PREFIX = {"185.220.", "45.153.", "198.98.", "171.25."};

    private final Random rnd;
    private final Population pop;

    TxFactory(Random rnd, Population pop) {
        this.rnd = rnd;
        this.pop = pop;
    }

    // ---------------------------------------------------------------- lecite

    /** Operazione lecita ordinaria: carta (POS/e-commerce/ATM) o bonifico a un contatto abituale. */
    Tx normal(Customer c, Instant ts, double cardPct) {
        if (rnd.nextDouble() * 100 < cardPct) {
            int r = rnd.nextInt(100);
            if (r < 65) {
                return pos(c, ts, null, "NORMAL");
            }
            if (r < 90) {
                return ecom(c, ts, "NORMAL");
            }
            return atm(c, ts, "NORMAL");
        }
        return sepaKnown(c, ts, "NORMAL");
    }

    /** Casi lleciti ma "strani": servono a misurare i falsi positivi. */
    Tx anomaly(Customer c, Instant ts) {
        return switch (rnd.nextInt(4)) {
            case 0 -> {
                PosMerchant m = Catalog.POS.get(rnd.nextBoolean() ? 14 : 15);
                yield card(Kind.CARD_POS, c, money(900 + rnd.nextInt(1500)), c.homeCountry(), m.name(), c.city(), m.mcc(),
                        "051", null, null, null, true, "NORMAL:ANOMALY_LARGE_PURCHASE", ts);
            }
            case 1 -> {
                OnlineMerchant m = Catalog.ONLINE.get(c.favoriteEcom().get(0));
                yield card(Kind.CARD_ECOM, c, money(40 + rnd.nextInt(80)), m.country(), m.name(), "ONLINE", m.mcc(), "812",
                        "DEV-" + Long.toHexString(rnd.nextLong() & 0xFFFFFFFFL), c.homeIp(), c.homeCountry(), true,
                        "NORMAL:ANOMALY_NEW_DEVICE_SCA", ts);
            }
            case 2 -> card(Kind.CARD_ECOM, c, money(25 + rnd.nextInt(35)), "MT", "BETFAST CASINO", "ONLINE", "7995", "812",
                    c.devices().get(0), c.homeIp(), c.homeCountry(), true, "NORMAL:ANOMALY_GAMBLING_SMALL", ts);
            default -> {
                String iban = Iban.generate("IT", rnd);
                yield sepa(c, money(200 + rnd.nextInt(500)), iban, name(), c.devices().get(0), c.homeIp(), c.homeCountry(), true,
                        null, "NORMAL:ANOMALY_FIRST_BENEFICIARY", ts);
            }
        };
    }

    /** Storico retrodatato: ogni cliente apprende device, paesi, beneficiari e importi abituali. */
    Tx warmup(Customer c, Instant now, int round, int rounds, double cardPct) {
        long daysBack = Math.max(1, Math.round(30.0 * (rounds - round) / rounds));
        LocalDate day = now.atZone(ROME).toLocalDate().minusDays(daysBack);
        int hour = c.activeFromHour() + rnd.nextInt(Math.max(1, c.activeToHour() - c.activeFromHour() + 1));
        Instant ts = day.atTime(Math.min(hour, 23), rnd.nextInt(60), rnd.nextInt(60)).atZone(ROME).toInstant();
        if (rnd.nextDouble() * 100 < cardPct) {
            int r = rnd.nextInt(100);
            return r < 65 ? pos(c, ts, null, "NORMAL:WARMUP") : r < 92 ? ecom(c, ts, "NORMAL:WARMUP") : atm(c, ts, "NORMAL:WARMUP");
        }
        return sepaKnown(c, ts, "NORMAL:WARMUP");
    }

    private Tx pos(Customer c, Instant ts, PosMerchant forced, String label) {
        PosMerchant m = forced != null ? forced : Catalog.POS.get(c.favoritePos().get(rnd.nextInt(c.favoritePos().size())));
        double amount = m.typicalAmount() * Math.exp(rnd.nextGaussian() * 0.35);
        return card(Kind.CARD_POS, c, money(Math.min(amount, 400)), c.homeCountry(), m.name(), c.city(), m.mcc(),
                rnd.nextBoolean() ? "051" : "071", null, null, null, false, label, ts);
    }

    private Tx ecom(Customer c, Instant ts, String label) {
        OnlineMerchant m = Catalog.ONLINE.get(c.favoriteEcom().get(rnd.nextInt(c.favoriteEcom().size())));
        double amount = c.avgCard() * 1.5 * Math.exp(rnd.nextGaussian() * 0.4);
        amount = Math.min(Math.max(amount, 5), 350);
        boolean sca = amount >= 30 && rnd.nextInt(100) < 92;
        return card(Kind.CARD_ECOM, c, money(amount), m.country(), m.name(), "ONLINE", m.mcc(), "812",
                c.devices().get(rnd.nextInt(c.devices().size())), c.homeIp(), c.homeCountry(), sca, label, ts);
    }

    private Tx atm(Customer c, Instant ts, String label) {
        int[] cuts = {20, 50, 100, 100, 150, 200};
        return card(Kind.ATM, c, BigDecimal.valueOf(cuts[rnd.nextInt(cuts.length)]).setScale(2), c.homeCountry(), "ATM " + c.city(),
                c.city(), "6011", "051", null, null, null, false, label, ts);
    }

    private Tx sepaKnown(Customer c, Instant ts, String label) {
        Customer.Contact k = c.contacts().get(rnd.nextInt(100) < 75 ? 0 : rnd.nextInt(c.contacts().size()));
        double amount = Math.min(c.avgSepa() * Math.exp(rnd.nextGaussian() * 0.35), 1400);
        return sepa(c, money(amount), k.iban(), k.name(), c.devices().get(rnd.nextInt(c.devices().size())), c.homeIp(),
                c.homeCountry(), true, null, label, ts);
    }

    // ---------------------------------------------------------------- frodi

    List<Step> fraud(Scenario s, Instant now) {
        return switch (s) {
            case CARD_TESTING -> cardTesting(now);
            case CLONED_CARD_TRAVEL -> clonedCardTravel(now);
            case ECOM_NEW_DEVICE -> ecomNewDevice(now);
            case ACCOUNT_TAKEOVER -> accountTakeover(now);
            case MULE_NETWORK -> muleNetwork(now);
            case STRUCTURING -> structuring(now);
            case ATM_CASHOUT -> atmCashout(now);
        };
    }

    /** Il frodatore prova la carta rubata con tanti micro-acquisti su siti diversi, da un IP anonimo. */
    private List<Step> cardTesting(Instant now) {
        Customer c = pop.any(rnd);
        String device = newDevice();
        String ip = anonIp();
        String label = "FRAUD:" + Scenario.CARD_TESTING;
        List<Step> steps = new ArrayList<>();
        long t = 0;
        int n = 6 + rnd.nextInt(4);
        for (int i = 0; i < n; i++) {
            OnlineMerchant m = Catalog.TEST_SITES.get(rnd.nextInt(Catalog.TEST_SITES.size()));
            steps.add(new Step(t, card(Kind.CARD_ECOM, c, BigDecimal.valueOf(0.5 + rnd.nextInt(10) * 0.1).setScale(2, RoundingMode.HALF_UP),
                    m.country(), m.name(), "ONLINE", m.mcc(), "812", device, ip, "US", false, label, now.plusMillis(t))));
            t += 1500 + rnd.nextInt(3500);
        }
        return steps;
    }

    /** Carta clonata: acquisto reale in Italia, poco dopo un acquisto costoso dall'altra parte del mondo. */
    private List<Step> clonedCardTravel(Instant now) {
        Customer c = pop.any(rnd);
        PosMerchant home = Catalog.POS.get(c.favoritePos().get(0));
        ForeignSpot far = Catalog.FAR_POS.get(rnd.nextInt(Catalog.FAR_POS.size()));
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(0, card(Kind.CARD_POS, c, money(home.typicalAmount()), c.homeCountry(), home.name(), c.city(), home.mcc(),
                "051", null, null, null, false, "NORMAL:TRAVEL_PRELUDE", now.minus(Duration.ofMinutes(35)))));
        steps.add(new Step(1500, card(Kind.CARD_POS, c, money(700 + rnd.nextInt(2300)), far.country(), far.name(), far.city(), far.mcc(),
                "051", null, null, null, false, "FRAUD:" + Scenario.CLONED_CARD_TRAVEL, now.plusMillis(1500))));
        return steps;
    }

    /** Acquisto e-commerce ad alto rischio con dispositivo mai visto, IP spesso anonimo e senza 3DS. */
    private List<Step> ecomNewDevice(Instant now) {
        Customer c = pop.any(rnd);
        OnlineMerchant m = Catalog.RISKY_ONLINE.get(rnd.nextInt(Catalog.RISKY_ONLINE.size()));
        boolean anon = rnd.nextInt(100) < 60;
        return List.of(new Step(0, card(Kind.CARD_ECOM, c, money(450 + rnd.nextInt(1600)), m.country(), m.name(), "ONLINE", m.mcc(),
                "812", newDevice(), anon ? anonIp() : "92." + rnd.nextInt(250) + "." + rnd.nextInt(250) + "." + (1 + rnd.nextInt(250)),
                anon ? "NL" : "GB", false, "FRAUD:" + Scenario.ECOM_NEW_DEVICE, now)));
    }

    /** Il frodatore cambia le credenziali dell'home banking e svuota il conto con un bonifico verso un IBAN nuovo. */
    private List<Step> accountTakeover(Instant now) {
        Customer c = pop.any(rnd);
        String cc = new String[]{"LT", "GB", "ES", "NL"}[rnd.nextInt(4)];
        return List.of(new Step(0, sepa(c, money(1800 + rnd.nextInt(5200)), Iban.generate(cc, rnd), name(), newDevice(), anonIp(), "NL", false,
                now.minus(Duration.ofMinutes(10 + rnd.nextInt(90))), "FRAUD:" + Scenario.ACCOUNT_TAKEOVER, now)));
    }

    /** Rete di money mule: tante vittime diverse inviano denaro allo stesso IBAN in poche ore. */
    private List<Step> muleNetwork(Instant now) {
        String mule = Iban.generate(rnd.nextBoolean() ? "LT" : "ES", rnd);
        String muleName = name();
        List<Step> steps = new ArrayList<>();
        int victims = 6 + rnd.nextInt(3);
        for (int i = 0; i < victims; i++) {
            Customer c = pop.any(rnd);
            long t = i * (1000L + rnd.nextInt(1500));
            steps.add(new Step(t, sepa(c, money(300 + rnd.nextInt(1100)), mule, muleName, c.devices().get(0), c.homeIp(), c.homeCountry(), true,
                    null, "FRAUD:" + Scenario.MULE_NETWORK, now.plusMillis(t))));
        }
        return steps;
    }

    /** Frazionamento: piu' bonifici appena sotto la soglia di 1000 EUR verso lo stesso beneficiario nuovo. */
    private List<Step> structuring(Instant now) {
        Customer c = pop.any(rnd);
        String iban = Iban.generate("DE", rnd);
        String bn = name();
        List<Step> steps = new ArrayList<>();
        int n = 4 + rnd.nextInt(2);
        long t = 0;
        for (int i = 0; i < n; i++) {
            steps.add(new Step(t, sepa(c, money(860 + rnd.nextInt(130)), iban, bn, c.devices().get(0), c.homeIp(), c.homeCountry(), true,
                    null, "FRAUD:" + Scenario.STRUCTURING, now.plusMillis(t))));
            t += 2000 + rnd.nextInt(2000);
        }
        return steps;
    }

    /** Cash-out: prelievi ATM ripetuti per importi tondi in un paese lontano e a rischio. */
    private List<Step> atmCashout(Instant now) {
        Customer c = pop.any(rnd);
        ForeignSpot far = Catalog.FAR_ATM.get(rnd.nextInt(Catalog.FAR_ATM.size()));
        List<Step> steps = new ArrayList<>();
        long t = 0;
        int n = 3 + rnd.nextInt(2);
        for (int i = 0; i < n; i++) {
            steps.add(new Step(t, card(Kind.ATM, c, BigDecimal.valueOf(500 + 100 * rnd.nextInt(3)).setScale(2), far.country(), far.name(),
                    far.city(), "6011", "051", null, null, null, false, "FRAUD:" + Scenario.ATM_CASHOUT, now.plusMillis(t))));
            t += 3000 + rnd.nextInt(3000);
        }
        return steps;
    }

    // ---------------------------------------------------------------- helper

    private Tx card(Kind kind, Customer c, BigDecimal amount, String country, String merchant, String city, String mcc, String entry,
                    String device, String ip, String ipCountry, boolean sca, String label, Instant ts) {
        return new Tx(kind, c, amount, "EUR", country, merchant, city, mcc, entry, device, ip, ipCountry, null, null, sca, null, label, ts);
    }

    private Tx sepa(Customer c, BigDecimal amount, String iban, String benName, String device, String ip, String ipCountry, boolean sca,
                    Instant credentialChangedAt, String label, Instant ts) {
        return new Tx(Kind.SEPA, c, amount, "EUR", null, null, null, null, null, device, ip, ipCountry, iban, benName, sca,
                credentialChangedAt, label, ts);
    }

    /** Evita importi "tondi" casuali nei flussi leciti, che farebbero scattare la regola dei prelievi tondi. */
    private BigDecimal money(double v) {
        BigDecimal b = BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
        if (b.doubleValue() >= 100 && b.remainder(BigDecimal.valueOf(100)).signum() == 0) {
            b = b.add(BigDecimal.valueOf(0.37));
        }
        return b;
    }

    private String newDevice() {
        return "DEV-" + Long.toHexString(rnd.nextLong() & 0xFFFFFFFFL);
    }

    private String anonIp() {
        return ANON_PREFIX[rnd.nextInt(ANON_PREFIX.length)] + rnd.nextInt(250) + "." + (1 + rnd.nextInt(250));
    }

    private String name() {
        return Catalog.FIRST_NAMES.get(rnd.nextInt(Catalog.FIRST_NAMES.size())) + " "
                + Catalog.LAST_NAMES.get(rnd.nextInt(Catalog.LAST_NAMES.size()));
    }
}
