package com.fraud.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Decision;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.parser.InvalidMessageException;
import com.fraud.engine.parser.Iso20022Parser;
import com.fraud.engine.parser.Iso8583Parser;
import com.fraud.engine.profile.ProfileSnapshot;
import com.fraud.engine.rules.FraudRule;
import com.fraud.engine.rules.Rules;
import com.fraud.engine.scoring.ListService;
import com.fraud.engine.scoring.RuleConfigService;
import com.fraud.engine.scoring.ScoringService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineLogicTest {

    private static final Instant NOW = Instant.parse("2026-11-29T14:00:00Z");
    private final ObjectMapper mapper = new ObjectMapper();

    private static Transaction tx(Channel ch, double eur, String country, Instant ts) {
        return new Transaction("t" + ts.toEpochMilli() + eur, ch, "X", "C1", "453912******1234", BigDecimal.valueOf(eur),
                BigDecimal.valueOf(eur), "EUR", country, "SHOP", "5411", "T1", "dev1", "93.1.1.1",
                ch == Channel.SEPA_CREDIT_TRANSFER ? "IT60X0542811101000000123456" : null, null, true, ts, null, null);
    }

    private static ProfileSnapshot profile(long n, double mean, double std, double max, String lastCountry, Instant lastTs,
                                           List<ProfileSnapshot.Recent> recent) {
        return new ProfileSnapshot("C1", n, mean, std, max, lastCountry, lastTs, Set.of("IT"), Set.of("dev1"), Set.of(),
                new int[24], recent, 0);
    }

    @Test
    void parsesIso8583Authorization() {
        Iso8583Parser parser = new Iso8583Parser(mapper, Clock.fixed(Instant.parse("2026-11-29T12:00:00Z"), ZoneOffset.UTC));
        String json = """
                {"mti":"0200","de2":"453912******1234","de3":"000000","de4":"000000012550","de7":"1129114027",
                 "de11":"123456","de18":"5411","de22":"812","de37":"000000123456","de41":"TERM0001","de42":"M1",
                 "de43":"CONAD MILANO          MILANO       ITA","de49":"978",
                 "ext":{"txId":"abc","customerId":"C1","deviceId":"d1","ipAddress":"1.2.3.4","sca":true,"testLabel":"NORMAL"}}""";
        Transaction t = parser.parse(json);
        assertEquals(Channel.CARD_ECOM, t.channel());
        assertEquals(new BigDecimal("125.50"), t.amount());
        assertEquals("IT", t.country());
        assertEquals("EUR", t.currency());
        assertEquals("CONAD MILANO", t.merchantName());
        assertEquals(Instant.parse("2026-11-29T11:40:27Z"), t.timestamp());
        assertTrue(t.scaApplied());
    }

    @Test
    void rejectsBrokenIso8583() {
        Iso8583Parser parser = new Iso8583Parser(mapper, Clock.systemUTC());
        assertThrows(InvalidMessageException.class, () -> parser.parse("{\"mti\":\"0200\"}"));
        assertThrows(InvalidMessageException.class, () -> parser.parse("not json"));
    }

    @Test
    void parsesIso20022Pacs008() {
        String json = """
                {"Document":{"FIToFICstmrCdtTrf":{
                  "GrpHdr":{"MsgId":"m1","CreDtTm":"2026-11-29T10:15:30Z","NbOfTxs":"1"},
                  "CdtTrfTxInf":{"PmtId":{"EndToEndId":"e","TxId":"tx-1"},
                    "IntrBkSttlmAmt":{"Ccy":"EUR","value":1500.00},
                    "Dbtr":{"Nm":"Mario"},"DbtrAcct":{"Id":{"IBAN":"IT60X0542811101000000111111"}},
                    "Cdtr":{"Nm":"Luigi"},"CdtrAcct":{"Id":{"IBAN":"DE89370400440532013000"}}},
                  "SplmtryData":{"Envlp":{"customerId":"C9","deviceId":"d","ipAddress":"1.1.1.1","ipCountry":"IT",
                    "credentialChangedAt":"2026-11-29T09:00:00Z"}}}}}""";
        Transaction t = new Iso20022Parser(mapper).parse(json);
        assertEquals(Channel.SEPA_CREDIT_TRANSFER, t.channel());
        assertEquals("DE", t.beneficiaryCountry());
        assertEquals("C9", t.customerId());
        assertNotNull(t.credentialChangedAt());
    }

    @Test
    void velocityTriggersOnBurst() {
        List<ProfileSnapshot.Recent> recent = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            recent.add(new ProfileSnapshot.Recent("r" + i, NOW.minusSeconds(60L * i), 20, Channel.CARD_POS));
        }
        var sig = new Rules.Velocity().evaluate(tx(Channel.CARD_POS, 20, "IT", NOW),
                profile(10, 30, 10, 80, "IT", NOW.minusSeconds(60), recent), new FraudRule.Params(1, 5, 15));
        assertNotNull(sig);
        assertTrue(sig.severity() >= 40);
        assertNull(new Rules.Velocity().evaluate(tx(Channel.CARD_POS, 20, "IT", NOW),
                profile(10, 30, 10, 80, "IT", NOW.minusSeconds(60), List.of()), new FraudRule.Params(1, 5, 15)));
    }

    @Test
    void impossibleTravelDetectsItalyToBrazilInMinutes() {
        var p = profile(10, 30, 10, 80, "IT", NOW.minusSeconds(20 * 60), List.of());
        var sig = new Rules.ImpossibleTravel().evaluate(tx(Channel.CARD_POS, 50, "BR", NOW), p, new FraudRule.Params(1, 900, 0));
        assertNotNull(sig);
        assertTrue(sig.severity() >= 70);
        // stesso viaggio in 12 ore e' plausibile
        var ok = profile(10, 30, 10, 80, "IT", NOW.minusSeconds(12 * 3600), List.of());
        assertNull(new Rules.ImpossibleTravel().evaluate(tx(Channel.CARD_POS, 50, "BR", NOW), ok, new FraudRule.Params(1, 900, 0)));
    }

    @Test
    void amountAnomalyIgnoresNormalSpendAndFlagsOutlier() {
        var p = profile(40, 40, 15, 120, "IT", NOW.minusSeconds(3600), List.of());
        var rule = new Rules.AmountAnomaly();
        var params = new FraudRule.Params(0.8, 3, 3);
        assertNull(rule.evaluate(tx(Channel.CARD_POS, 70, "IT", NOW), p, params));
        assertNotNull(rule.evaluate(tx(Channel.CARD_POS, 900, "IT", NOW), p, params));
    }

    @Test
    void scoringCombinesRulesAndAppliesBlacklist() {
        RuleConfigService configs = new RuleConfigService(null) {
            @Override
            public FraudRule.Params activeParams(String code) {
                return code.equals("VELOCITY") ? new FraudRule.Params(1, 5, 15) : new FraudRule.Params(1, 900, 0);
            }
        };
        boolean[] blacklisted = {false};
        ListService lists = new ListService(null) {
            @Override
            public String blacklisted(Transaction t) {
                return blacklisted[0] ? "PAN:453912******1234" : null;
            }

            @Override
            public String whitelisted(Transaction t) {
                return null;
            }
        };
        var props = new FraudProperties(null, new FraudProperties.Thresholds(40, 70, 15), null);
        var scoring = new ScoringService(List.of(new Rules.Velocity(), new Rules.ImpossibleTravel()), configs, lists, props);

        Transaction t = tx(Channel.CARD_POS, 50, "BR", NOW);
        List<ProfileSnapshot.Recent> recent = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            recent.add(new ProfileSnapshot.Recent("r" + i, NOW.minusSeconds(60L * i), 20, Channel.CARD_POS));
        }
        var r = scoring.score(t, profile(10, 30, 10, 80, "IT", NOW.minusSeconds(20 * 60), recent));
        assertEquals(Decision.DECLINE, r.decision());
        assertTrue(r.hits().stream().anyMatch(h -> h.rule().equals("CORRELATION_BONUS")));

        blacklisted[0] = true;
        var b = scoring.score(t, ProfileSnapshot.empty("C1"));
        assertEquals(100, b.score());
        assertEquals(Decision.DECLINE, b.decision());
    }

    @Test
    void thresholdsMapScoreToDecision() {
        var props = new FraudProperties(null, new FraudProperties.Thresholds(40, 70, 15), null);
        var scoring = new ScoringService(List.of(), new RuleConfigService(null), new ListService(null), props);
        assertEquals(Decision.APPROVE, scoring.decide(39));
        assertEquals(Decision.REVIEW, scoring.decide(40));
        assertEquals(Decision.REVIEW, scoring.decide(69));
        assertEquals(Decision.DECLINE, scoring.decide(70));
    }
}
