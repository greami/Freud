package com.fraud.engine.scoring;

import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Decision;
import com.fraud.engine.model.RuleHit;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.persistence.AlertEntity;
import com.fraud.engine.persistence.ListEntryEntity;
import com.fraud.engine.persistence.RuleConfigEntity;
import com.fraud.engine.persistence.RuleHitEntity;
import com.fraud.engine.persistence.TransactionEntity;
import com.fraud.engine.persistence.Repositories.AlertRepository;
import com.fraud.engine.persistence.Repositories.ListEntryRepository;
import com.fraud.engine.persistence.Repositories.RuleConfigRepository;
import com.fraud.engine.persistence.Repositories.RuleHitRepository;
import com.fraud.engine.persistence.Repositories.TransactionRepository;
import com.fraud.engine.profile.ProfileService;
import com.fraud.engine.profile.ProfileSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ServiceCoverageTest {
    private static final Instant NOW = Instant.parse("2026-11-29T14:00:00Z");

    private static Transaction tx(Channel channel, double amount) {
        return new Transaction("tx1", channel, "ISO8583", "C1", "PAN",
                BigDecimal.valueOf(amount), BigDecimal.valueOf(amount), "EUR", "IT", "Shop", "5411",
                "term", "device", "1.2.3.4",
                channel == Channel.SEPA_CREDIT_TRANSFER ? "DE89370400440532013000" : null, "Name",
                true, NOW, null, "NORMAL");
    }

    private static FraudProperties props() {
        return new FraudProperties(new FraudProperties.Topics("card", "sepa", "dlq", "decisions"),
                new FraudProperties.Thresholds(40, 70, 15),
                new FraudProperties.Security("12345678901234567890123456789012", 2, true, "admin", "analyst"));
    }

    @Mock StringRedisTemplate redis;
    @Mock HashOperations<String, Object, Object> hashes;
    @Mock SetOperations<String, String> sets;
    @Mock ZSetOperations<String, String> zsets;
    @Mock ListEntryRepository listRepo;
    @Mock RuleConfigRepository configRepo;
    @Mock TransactionRepository transactions;
    @Mock RuleHitRepository hits;
    @Mock AlertRepository alerts;

    @Test
    void listServiceRefreshesAndMatchesAllEntryTypes() {
        ListEntryEntity black = new ListEntryEntity();
        black.listType = "BLACKLIST";
        black.entryType = "PAN";
        black.value = "PAN";
        ListEntryEntity white = new ListEntryEntity();
        white.listType = "WHITELIST";
        white.entryType = "CUSTOMER";
        white.value = "C1";
        when(listRepo.findAll()).thenReturn(List.of(black, white));
        ListService service = new ListService(listRepo);
        service.refresh();
        assertEquals("PAN:PAN", service.blacklisted(tx(Channel.CARD_POS, 10)));
        assertEquals("CUSTOMER:C1", service.whitelisted(tx(Channel.CARD_POS, 10)));

        ListEntryEntity ib = new ListEntryEntity();
        ib.listType = "BLACKLIST";
        ib.entryType = "IBAN";
        ib.value = "DE89370400440532013000";
        when(listRepo.findAll()).thenReturn(List.of(ib));
        service.refresh();
        assertEquals("IBAN:DE89370400440532013000", service.blacklisted(tx(Channel.SEPA_CREDIT_TRANSFER, 10)));
        assertNull(service.whitelisted(tx(Channel.CARD_POS, 10)));
    }

    @Test
    void ruleConfigServiceCachesEnabledAndDisabledRules() {
        RuleConfigEntity enabled = new RuleConfigEntity();
        enabled.code = "A";
        enabled.enabled = true;
        enabled.weight = 1.5;
        enabled.threshold1 = 2;
        enabled.threshold2 = 3;
        RuleConfigEntity disabled = new RuleConfigEntity();
        disabled.code = "B";
        disabled.enabled = false;
        when(configRepo.findAll()).thenReturn(List.of(enabled, disabled));
        RuleConfigService service = new RuleConfigService(configRepo);
        service.refresh();
        assertEquals(new com.fraud.engine.rules.FraudRule.Params(1.5, 2, 3), service.activeParams("A"));
        assertNull(service.activeParams("B"));
        assertNull(service.activeParams("missing"));
    }

    @Test
    void profileServiceReadsRecentStatsAndUpdatesApprovedBaseline() {
        when(redis.opsForHash()).thenReturn(hashes);
        when(redis.opsForSet()).thenReturn(sets);
        when(redis.opsForZSet()).thenReturn(zsets);
        when(hashes.entries("prof:C1")).thenReturn(Map.of("lastCountry", "IT", "lastTs",
                Long.toString(NOW.minusSeconds(100).toEpochMilli())));
        when(hashes.entries("prof:C1:stats:sepa")).thenReturn(Map.of("n", "2", "mean", "10.0", "m2", "8.0", "max", "12.0"));
        when(hashes.entries("prof:C1:hours")).thenReturn(Map.of("2", "4", "23", "1"));
        when(zsets.rangeByScore(eq("prof:C1:recent"), anyDouble(), eq(Double.POSITIVE_INFINITY)))
                .thenReturn(Set.of("r1|" + NOW.minusSeconds(30).toEpochMilli() + "|11.0|CARD_POS"));
        when(sets.members("prof:C1:countries")).thenReturn(Set.of("IT"));
        when(sets.members("prof:C1:devices")).thenReturn(Set.of("device"));
        when(sets.members("prof:C1:bens")).thenReturn(Set.of());
        when(zsets.rangeByScore(eq("ben:DE89370400440532013000:senders"), anyDouble(), eq(Double.POSITIVE_INFINITY)))
                .thenReturn(Set.of("C2", "C1"));

        ProfileService service = new ProfileService(redis);
        ProfileSnapshot snapshot = service.snapshot(tx(Channel.SEPA_CREDIT_TRANSFER, 11));
        assertEquals(2, snapshot.txCount());
        assertEquals(Math.sqrt(8), snapshot.std(), 0.01);
        assertEquals(1, snapshot.recent().size());
        assertEquals(1, snapshot.beneficiarySenders());

        Transaction sepa = tx(Channel.SEPA_CREDIT_TRANSFER, 20);
        service.update(sepa, Decision.APPROVE);
        verify(zsets).add(eq("prof:C1:recent"), contains("tx1|"), anyDouble());
        verify(redis, atLeastOnce()).expire(anyString(), any(java.time.Duration.class));
        verify(hashes).putAll(eq("prof:C1:stats:sepa"), anyMap());
        verify(sets).add("prof:C1:countries", "IT");

        service.update(tx(Channel.CARD_POS, 5), Decision.DECLINE);
        verify(hashes, never()).putAll(eq("prof:C1:stats:card"), anyMap());
    }

    @Test
    void profileServiceReturnsEmptyAndHandlesNullRedisCollections() {
        when(redis.opsForHash()).thenReturn(hashes);
        when(redis.opsForSet()).thenReturn(sets);
        when(redis.opsForZSet()).thenReturn(zsets);
        when(hashes.entries("prof:C1")).thenReturn(Map.of());
        when(redis.hasKey("prof:C1:recent")).thenReturn(false);
        ProfileService service = new ProfileService(redis);
        assertEquals(0, service.snapshot(tx(Channel.CARD_POS, 1)).txCount());
        assertEquals(0, service.snapshot(tx(Channel.SEPA_CREDIT_TRANSFER, 1)).beneficiarySenders());
        when(hashes.entries("prof:C1")).thenReturn(Map.of("lastCountry", "IT"));
        when(hashes.entries("prof:C1:stats:card")).thenReturn(Map.of());
        when(hashes.entries("prof:C1:hours")).thenReturn(Map.of());
        when(zsets.rangeByScore(anyString(), anyDouble(), anyDouble())).thenReturn(null);
        when(sets.members(anyString())).thenReturn(null);
        assertNotNull(service.snapshot(tx(Channel.CARD_POS, 1)).countries());
    }

    @Test
    void scoringServiceSkipsMissingConfigsAndWhitelists() {
        com.fraud.engine.rules.FraudRule rule = new com.fraud.engine.rules.FraudRule() {
            public String code() { return "R"; }
            public Signal evaluate(Transaction t, ProfileSnapshot p, Params c) {
                return Signal.of(60, "x");
            }
        };
        RuleConfigService configs = mock(RuleConfigService.class);
        ListService lists = mock(ListService.class);
        when(configs.activeParams("R")).thenReturn(new com.fraud.engine.rules.FraudRule.Params(1, 0, 0));
        when(lists.blacklisted(any())).thenReturn(null);
        when(lists.whitelisted(any())).thenReturn("CUSTOMER:C1");
        ScoringService service = new ScoringService(List.of(rule), configs, lists, props());
        ScoringService.Result result = service.score(tx(Channel.CARD_POS, 10), ProfileSnapshot.empty("C1"));
        assertEquals(30, result.score());
        assertEquals(Decision.APPROVE, result.decision());
        assertTrue(result.hits().stream().anyMatch(h -> h.rule().equals("WHITELIST")));

        when(configs.activeParams("R")).thenReturn(null);
        assertEquals(0, service.score(tx(Channel.CARD_POS, 10), ProfileSnapshot.empty("C1")).score());
        verify(configs, atLeastOnce()).activeParams("R");
    }

    @Test
    void resultStorePersistsFullResultAndOnlyAlertsNonApproval() {
        ResultStore store = new ResultStore(transactions, hits, alerts);
        when(transactions.existsById("tx1")).thenReturn(true);
        assertTrue(store.exists("tx1"));
        List<RuleHit> ruleHits = List.of(new RuleHit("R", 60, 1, 60,
                "a".repeat(600)));
        ScoringService.Result decline = new ScoringService.Result(70, Decision.DECLINE, ruleHits);
        store.save(tx(Channel.CARD_POS, 10), decline, 12);
        ArgumentCaptor<TransactionEntity> tCaptor = ArgumentCaptor.forClass(TransactionEntity.class);
        verify(transactions).save(tCaptor.capture());
        assertEquals("CARD_POS", tCaptor.getValue().channel);
        ArgumentCaptor<List<RuleHitEntity>> hCaptor = ArgumentCaptor.forClass(List.class);
        verify(hits).saveAll(hCaptor.capture());
        assertEquals(500, hCaptor.getValue().get(0).detail.length());
        verify(alerts).save(any(AlertEntity.class));

        reset(transactions, hits, alerts);
        ScoringService.Result approve = new ScoringService.Result(0, Decision.APPROVE, List.of());
        store.save(tx(Channel.CARD_POS, 10), approve, 1);
        verify(hits).saveAll(List.of());
        verify(alerts, never()).save(any());
    }
}
