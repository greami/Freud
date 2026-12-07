package com.fraud.engine.rules;

import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.parser.Iso20022Parser;
import com.fraud.engine.parser.Iso8583Parser;
import com.fraud.engine.parser.InvalidMessageException;
import com.fraud.engine.profile.ProfileSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RulesCoverageTest {
    private static final Instant NOW = Instant.parse("2026-11-29T14:00:00Z");
    private static final FraudRule.Params P = new FraudRule.Params(1, 5, 15);

    private static Transaction tx(Channel channel, double amount, String country) {
        return new Transaction("id-" + amount + channel, channel, "TEST", "C1", "4111******1111",
                BigDecimal.valueOf(amount), BigDecimal.valueOf(amount), "EUR", country, "Shop", "5411",
                "term", "device", "185.220.1.1",
                channel == Channel.SEPA_CREDIT_TRANSFER ? "DE89370400440532013000" : null, "Beneficiary",
                false, NOW, null, null);
    }

    private static Transaction tx(Channel channel, double amount, String country, Instant changed, String iban,
                                   String device, String ip, boolean sca) {
        return new Transaction("id-" + amount + channel + changed, channel, "TEST", "C1", "4111******1111",
                BigDecimal.valueOf(amount), BigDecimal.valueOf(amount), "EUR", country, "Shop", "7995",
                "term", device, ip, iban, "Beneficiary", sca, NOW, changed, null);
    }

    private static ProfileSnapshot profile(long count, double mean, double std, double max, String lastCountry,
                                           Instant lastTs, Set<String> countries, Set<String> devices,
                                           Set<String> beneficiaries, int[] hours, List<ProfileSnapshot.Recent> recent,
                                           int senders) {
        return new ProfileSnapshot("C1", count, mean, std, max, lastCountry, lastTs, countries, devices,
                beneficiaries, hours, recent, senders);
    }

    private static ProfileSnapshot emptyProfile() {
        return ProfileSnapshot.empty("C1");
    }

    @Test
    void velocityAndCardTestingCoverThresholds() {
        List<ProfileSnapshot.Recent> recent = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            recent.add(new ProfileSnapshot.Recent("r" + i, NOW.minusSeconds(i * 60L), 1, Channel.CARD_ECOM));
        }
        ProfileSnapshot p = profile(10, 20, 5, 100, "IT", NOW.minusSeconds(60), Set.of("IT"),
                Set.of("device"), Set.of(), new int[24], recent, 0);
        assertEquals("VELOCITY", new Rules.Velocity().code());
        assertNotNull(new Rules.Velocity().evaluate(tx(Channel.CARD_POS, 20, "IT"), p, P));
        assertNull(new Rules.Velocity().evaluate(tx(Channel.CARD_POS, 20, "IT"), emptyProfile(),
                new FraudRule.Params(1, 10, 20)));

        assertNull(new Rules.CardTesting().evaluate(tx(Channel.CARD_POS, 1, "IT"), p, P));
        assertNotNull(new Rules.CardTesting().evaluate(tx(Channel.CARD_ECOM, 1, "IT"), p,
                new FraudRule.Params(1, 3, 0)));
        assertNull(new Rules.CardTesting().evaluate(tx(Channel.CARD_ECOM, 3, "IT"), p, P));
        assertTrue(new Rules.CardTesting().code().contains("CARD"));
    }

    @Test
    void amountAndTravelRulesCoverNormalAndOutlierPaths() {
        Rules.AmountAnomaly amount = new Rules.AmountAnomaly();
        assertNull(amount.evaluate(tx(Channel.CARD_POS, 49, "IT"), emptyProfile(), P));
        assertNull(amount.evaluate(tx(Channel.CARD_POS, 500, "IT"),
                profile(2, 20, 3, 100, "IT", NOW, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0),
                new FraudRule.Params(1, 3, 3)));
        assertNotNull(amount.evaluate(tx(Channel.CARD_POS, 1200, "IT"),
                profile(2, 20, 3, 100, "IT", NOW, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0),
                new FraudRule.Params(1, 3, 3)));
        assertNotNull(amount.evaluate(tx(Channel.CARD_POS, 500, "IT"),
                profile(10, 50, 0, 100, "IT", NOW, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0),
                new FraudRule.Params(1, 3, 3)));
        assertNull(amount.evaluate(tx(Channel.CARD_POS, 60, "IT"),
                profile(10, 50, 10, 100, "IT", NOW, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0),
                new FraudRule.Params(1, 3, 3)));

        Rules.ImpossibleTravel travel = new Rules.ImpossibleTravel();
        assertNull(travel.evaluate(tx(Channel.CARD_POS, 10, "IT"), emptyProfile(), P));
        assertNull(travel.evaluate(tx(Channel.CARD_POS, 10, "IT"),
                profile(1, 1, 1, 1, "IT", NOW.minusSeconds(10), Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0), P));
        assertNull(travel.evaluate(tx(Channel.CARD_POS, 10, "ZZ"),
                profile(1, 1, 1, 1, "IT", NOW.minusSeconds(10), Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0), P));
        assertNotNull(travel.evaluate(tx(Channel.CARD_POS, 10, "BR"),
                profile(1, 1, 1, 1, "IT", NOW.minusSeconds(60), Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0),
                new FraudRule.Params(1, 900, 0)));
        assertNull(travel.evaluate(tx(Channel.CARD_POS, 10, "BR"),
                profile(1, 1, 1, 1, "IT", NOW.minusSeconds(12 * 3600L), Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0),
                new FraudRule.Params(1, 900, 0)));
    }

    @Test
    void countryMccDeviceAndNightRulesCoverBranches() {
        Rules.HighRiskCountry country = new Rules.HighRiskCountry();
        assertNotNull(country.evaluate(tx(Channel.CARD_POS, 10, "NG"),
                profile(1, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0), P));
        assertNotNull(country.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 10, "IT", null, "NG123", "device",
                "1.1.1.1", true),
                profile(1, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0), P));
        assertNull(country.evaluate(tx(Channel.CARD_POS, 10, "NG"),
                profile(1, 1, 1, 1, null, null, Set.of("NG"), Set.of(), Set.of("DE89370400440532013000"),
                        new int[24], List.of(), 0), P));
        assertNull(country.evaluate(tx(Channel.CARD_POS, 10, "IT"),
                profile(1, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 0), P));

        Rules.HighRiskMcc mcc = new Rules.HighRiskMcc();
        assertNull(mcc.evaluate(tx(Channel.CARD_POS, 10, "IT"), emptyProfile(), P));
        assertEquals(35, mcc.evaluate(tx(Channel.CARD_POS, 10, "IT", null, null, null, null, true), emptyProfile(),
                new FraudRule.Params(1, 100, 0)).severity());
        assertEquals(60, mcc.evaluate(tx(Channel.CARD_POS, 200, "IT", null, null, null, null, true), emptyProfile(),
                new FraudRule.Params(1, 100, 0)).severity());

        Rules.NewDeviceIp device = new Rules.NewDeviceIp();
        assertNull(device.evaluate(tx(Channel.CARD_POS, 10, "IT"), emptyProfile(), P));
        assertEquals(15, device.evaluate(tx(Channel.CARD_ECOM, 10, "IT", null, null, "new", "1.1.1.1", true),
                emptyProfile(), P).severity());
        assertEquals(75, device.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 10, "IT", null, null, "new",
                "185.220.2.2", true), profile(3, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(),
                new int[24], List.of(), 0), P).severity());
        assertNull(device.evaluate(tx(Channel.CARD_ECOM, 10, "IT", null, null, "device", "1.1.1.1", true),
                profile(3, 1, 1, 1, null, null, Set.of(), Set.of("device"), Set.of(), new int[24], List.of(), 0), P));

        int[] hours = new int[24];
        hours[2] = 1;
        for (int i = 0; i < 10; i++) hours[(i + 6) % 24] = 2;
        Rules.NightUnusualHour night = new Rules.NightUnusualHour();
        Instant atNight = Instant.parse("2026-11-29T01:00:00Z");
        Transaction nightTx = new Transaction("night", Channel.CARD_POS, "TEST", "C1", null,
                BigDecimal.TEN, BigDecimal.TEN, "EUR", "IT", null, null, null, null, null, null, null,
                true, atNight, null, null);
        assertNotNull(night.evaluate(nightTx, profile(10, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(),
                hours, List.of(), 0), new FraudRule.Params(1, 20, 0)));
        assertNull(night.evaluate(tx(Channel.CARD_POS, 10, "IT"), profile(1, 1, 1, 1, null, null, Set.of(),
                Set.of(), Set.of(), hours, List.of(), 0), new FraudRule.Params(1, 20, 0)));
    }

    @Test
    void transferRulesCoverThresholdAndOptionalSignals() {
        Rules.NewBeneficiaryHigh beneficiary = new Rules.NewBeneficiaryHigh();
        assertNull(beneficiary.evaluate(tx(Channel.CARD_POS, 1000, "IT"), emptyProfile(), P));
        assertNull(beneficiary.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 100, "IT"), emptyProfile(),
                new FraudRule.Params(1, 500, 0)));
        assertNotNull(beneficiary.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 1000, "IT"), emptyProfile(),
                new FraudRule.Params(1, 500, 0)));
        assertNull(beneficiary.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 1000, "IT"), profile(1, 1, 1, 1,
                null, null, Set.of(), Set.of(), Set.of("DE89370400440532013000"), new int[24], List.of(), 0),
                new FraudRule.Params(1, 500, 0)));

        Rules.MulePattern mule = new Rules.MulePattern();
        assertNull(mule.evaluate(tx(Channel.CARD_POS, 10, "IT"), emptyProfile(), P));
        assertNotNull(mule.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 10, "IT"),
                profile(1, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(), new int[24], List.of(), 4),
                P));

        Rules.Structuring structuring = new Rules.Structuring();
        assertNull(structuring.evaluate(tx(Channel.CARD_POS, 100, "IT"), emptyProfile(), P));
        assertNull(structuring.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 100, "IT"), emptyProfile(),
                new FraudRule.Params(1, 1000, 2)));
        List<ProfileSnapshot.Recent> transfers = List.of(
                new ProfileSnapshot.Recent("a", NOW.minusSeconds(60), 900, Channel.SEPA_CREDIT_TRANSFER));
        assertNotNull(structuring.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 900, "IT"),
                profile(1, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(), new int[24], transfers, 0),
                new FraudRule.Params(1, 1000, 2)));

        Rules.RoundAmountDrain round = new Rules.RoundAmountDrain();
        assertNull(round.evaluate(tx(Channel.CARD_POS, 100, "IT"), emptyProfile(),
                new FraudRule.Params(1, 200, 2)));
        assertNull(round.evaluate(tx(Channel.ATM, 250, "IT"), emptyProfile(),
                new FraudRule.Params(1, 200, 2)));
        List<ProfileSnapshot.Recent> rounds = List.of(
                new ProfileSnapshot.Recent("r", NOW.minusSeconds(60), 200, Channel.ATM));
        assertNotNull(round.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 300, "IT"),
                profile(1, 1, 1, 1, null, null, Set.of(), Set.of(), Set.of(), new int[24], rounds, 0),
                new FraudRule.Params(1, 200, 2)));
    }

    @Test
    void takeoverAndScaRulesCoverSignals() {
        Rules.AccountTakeover takeover = new Rules.AccountTakeover();
        assertNull(takeover.evaluate(tx(Channel.CARD_POS, 100, "IT", NOW.minusSeconds(10), null, "new", null, true),
                emptyProfile(), P));
        assertNull(takeover.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 100, "IT", NOW.plusSeconds(1),
                null, "new", null, true), emptyProfile(), P));
        assertNull(takeover.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 100, "IT", NOW.minusSeconds(8 * 3600),
                null, "new", null, true), emptyProfile(), P));
        assertNotNull(takeover.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 1200, "IT", NOW.minusSeconds(60),
                "DE123", "new", null, true), profile(3, 100, 10, 100, null, null, Set.of(), Set.of(),
                Set.of(), new int[24], List.of(), 0), new FraudRule.Params(1, 2, 0)));
        assertNull(takeover.evaluate(tx(Channel.SEPA_CREDIT_TRANSFER, 100, "IT", NOW.minusSeconds(60),
                "DE89370400440532013000", "device", null, true),
                profile(3, 100, 10, 100, null, null, Set.of(), Set.of("device"),
                        Set.of("DE89370400440532013000"), new int[24], List.of(), 0),
                new FraudRule.Params(1, 2, 0)));

        Rules.CnpNoSca sca = new Rules.CnpNoSca();
        assertNull(sca.evaluate(tx(Channel.CARD_POS, 100, "IT"), emptyProfile(), P));
        assertNull(sca.evaluate(tx(Channel.CARD_ECOM, 10, "IT", null, null, null, null, true),
                emptyProfile(), new FraudRule.Params(1, 5, 0)));
        assertNotNull(sca.evaluate(tx(Channel.CARD_ECOM, 10, "IT", null, null, null, null, false),
                emptyProfile(), new FraudRule.Params(1, 5, 0)));
    }

    @Test
    void parsersCoverIso8583FormatsAndFailures() {
        ObjectMapper mapper = new ObjectMapper();
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        Iso8583Parser parser = new Iso8583Parser(mapper, clock);
        String base = """
                {"mti":"%s","de2":"453912******1234","de3":"000000","de4":"000000012550","de7":"1231235959",
                 "de11":"123456","de18":"5411","de22":"812","de37":"000000123456","de41":"TERM0001","de42":"M1",
                 "de43":"CONAD MILANO          MILANO       ITA","de49":"978",
                 "ext":{"customerId":"C1","deviceId":"d1","ipAddress":"1.2.3.4","ipCountry":"IT","sca":true}}""";
        assertEquals("C1", parser.parse(base.formatted("0200")).customerId());
        assertTrue(parser.parse(base.formatted("0200")).id().startsWith("000000123456"));
        assertEquals(Channel.ATM, parser.parse(base.replace("\"de3\":\"000000\"", "\"de3\":\"010000\"")
                .replace("\"de22\":\"812\"", "\"de22\":\"051\"").formatted("0100")).channel());
        assertEquals(Channel.ATM, parser.parse(base.replace("\"de18\":\"5411\"", "\"de18\":\"6011\"")
                .replace("\"de22\":\"812\"", "\"de22\":\"051\"").formatted("0200")).channel());
        assertEquals(Channel.CARD_POS, parser.parse(base.replace("\"de22\":\"812\"", "\"de22\":\"051\"")
                .formatted("0200")).channel());
        assertEquals(Instant.parse("2025-12-31T23:59:59Z"), parser.parse(base.formatted("0200")).timestamp());
        assertThrows(InvalidMessageException.class, () -> parser.parse(base.formatted("9999")));
        assertThrows(InvalidMessageException.class, () -> parser.parse(base.replace("\"de43\":\"CONAD MILANO          MILANO       ITA\"", "\"de43\":\"short\"").formatted("0200")));
        assertThrows(InvalidMessageException.class, () -> parser.parse(base.replace("\"de49\":\"978\"", "\"de49\":\"abc\"").formatted("0200")));
        assertThrows(InvalidMessageException.class, () -> parser.parse(base.replace("\"de18\":\"5411\"", "\"de18\":\"\"").formatted("0200")));
        assertThrows(InvalidMessageException.class, () -> parser.parse("{"));
    }

    @Test
    void iso20022ParserCoversOptionalFieldsAndFailures() {
        ObjectMapper mapper = new ObjectMapper();
        Iso20022Parser parser = new Iso20022Parser(mapper);
        String json = """
                {"Document":{"FIToFICstmrCdtTrf":{
                  "GrpHdr":{"CreDtTm":"2026-11-29T10:15:30Z"},
                  "CdtTrfTxInf":{"PmtId":{"TxId":"tx-1"},"IntrBkSttlmAmt":{"Ccy":"USD","value":1500.00},
                   "DbtrAcct":{"Id":{"IBAN":"IT60X0542811101000000111111"}},
                   "Cdtr":{"Nm":"Luigi"},"CdtrAcct":{"Id":{"IBAN":"DE89370400440532013000"}}},
                  "SplmtryData":{"Envlp":{"customerId":"C9","deviceId":"d","ipAddress":"1.1.1.1",
                   "ipCountry":"IT","credentialChangedAt":"2026-11-29T09:00:00Z","sca":true}}}}}""";
        assertEquals("USD", parser.parse(json).currency());
        assertEquals("DE", parser.parse(json).beneficiaryCountry());
        assertTrue(parser.parse(json).scaApplied());
        String optional = json.replace(",\"credentialChangedAt\":\"2026-11-29T09:00:00Z\"", "");
        assertNull(parser.parse(optional).credentialChangedAt());
        assertThrows(InvalidMessageException.class, () -> parser.parse("{}"));
        assertThrows(InvalidMessageException.class, () -> parser.parse(json.replace("\"customerId\":\"C9\"", "\"customerId\":\"\"")));
        assertThrows(InvalidMessageException.class, () -> parser.parse(json.replace("\"value\":1500.00", "\"value\":\"bad\"")));
        assertThrows(InvalidMessageException.class, () -> parser.parse("not json"));
    }

    @Test
    void geoAndSnapshotHelpersCoverEdgeCases() {
        assertTrue(Geo.distanceKm("IT", "BR") > 300);
        assertEquals(-1, Geo.distanceKm("XX", "IT"));
        assertTrue(Geo.isAnonymizerIp("185.220.1.1"));
        assertFalse(Geo.isAnonymizerIp(null));
        assertFalse(Geo.isAnonymizerIp("1.2.3.4"));

        ProfileSnapshot p = ProfileSnapshot.empty("C");
        Instant now = NOW;
        List<ProfileSnapshot.Recent> recent = List.of(
                new ProfileSnapshot.Recent("in", now.minusSeconds(60), 1, Channel.ATM),
                new ProfileSnapshot.Recent("old", now.minusSeconds(1000), 1, Channel.ATM),
                new ProfileSnapshot.Recent("future", now.plusSeconds(1), 1, Channel.ATM));
        p = new ProfileSnapshot("C", 0, 0, 0, 0, null, null, Set.of(), Set.of(), Set.of(),
                new int[24], recent, 0);
        assertEquals(1, p.countRecent(now, java.time.Duration.ofMinutes(10), r -> true));
        assertEquals(0, p.countRecent(now, java.time.Duration.ofMinutes(10), r -> false));
    }
}
