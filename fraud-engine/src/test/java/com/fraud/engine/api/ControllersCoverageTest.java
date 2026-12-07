package com.fraud.engine.api;

import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.persistence.AlertEntity;
import com.fraud.engine.persistence.AuditEntity;
import com.fraud.engine.persistence.ListEntryEntity;
import com.fraud.engine.persistence.RuleConfigEntity;
import com.fraud.engine.persistence.RuleHitEntity;
import com.fraud.engine.persistence.TransactionEntity;
import com.fraud.engine.persistence.Repositories.AlertRepository;
import com.fraud.engine.persistence.Repositories.AuditRepository;
import com.fraud.engine.persistence.Repositories.ListEntryRepository;
import com.fraud.engine.persistence.Repositories.RuleConfigRepository;
import com.fraud.engine.persistence.Repositories.RuleHitRepository;
import com.fraud.engine.persistence.Repositories.TransactionRepository;
import com.fraud.engine.scoring.ListService;
import com.fraud.engine.scoring.RuleConfigService;
import com.fraud.engine.security.JwtService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ControllersCoverageTest {
    private static FraudProperties props(boolean secure) {
        return new FraudProperties(new FraudProperties.Topics("card", "sepa", "dlq", "decisions"),
                new FraudProperties.Thresholds(40, 70, 15),
                new FraudProperties.Security("12345678901234567890123456789012", 2, secure, "admin", "analyst"));
    }

    @Mock AlertRepository alerts;
    @Mock TransactionRepository transactions;
    @Mock RuleHitRepository hits;
    @Mock ListEntryRepository lists;
    @Mock AuditRepository audit;
    @Mock ListService listService;
    @Mock RuleConfigRepository rules;
    @Mock RuleConfigService ruleConfigService;
    @Mock JdbcTemplate jdbc;

    private static UsernamePasswordAuthenticationToken auth(String role) {
        return new UsernamePasswordAuthenticationToken("alice", "x",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    void authControllerLoginLogoutMeAndUnauthorized() {
        var users = mock(com.fraud.engine.persistence.Repositories.UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        JwtService jwt = new JwtService(props(true));
        com.fraud.engine.persistence.UserEntity user = new com.fraud.engine.persistence.UserEntity();
        user.username = "alice";
        user.passwordHash = "hash";
        user.role = "ANALYST";
        when(users.findById("alice")).thenReturn(Optional.of(user));
        when(encoder.matches("pw", "hash")).thenReturn(true);
        AuthController controller = new AuthController(users, encoder, jwt, props(true));
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertEquals("alice", controller.login(new AuthController.Login("alice", "pw"), response).get("username"));
        assertTrue(response.getHeader("Set-Cookie").contains("FRAUD_SESSION="));
        response = new MockHttpServletResponse();
        controller.logout(response);
        assertTrue(response.getHeader("Set-Cookie").contains("Max-Age=0"));
        assertEquals(List.of("ANALYST"), controller.me(auth("ANALYST")).get("roles"));
        when(encoder.matches("bad", "hash")).thenReturn(false);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.login(new AuthController.Login("alice", "bad"), new MockHttpServletResponse()));
        when(users.findById("missing")).thenReturn(Optional.empty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.login(new AuthController.Login("missing", "pw"), new MockHttpServletResponse()));
    }

    @Test
    void alertControllerListsAssignsResolvesAndAddsBlacklist() {
        AlertEntity alert = new AlertEntity();
        alert.id = 7L;
        alert.transactionId = "tx";
        alert.customerId = "C1";
        alert.status = "NEW";
        alert.decision = "REVIEW";
        alert.score = 50;
        TransactionEntity transaction = new TransactionEntity();
        transaction.id = "tx";
        transaction.customerId = "C1";
        transaction.maskedPan = "PAN";
        transaction.amountEur = BigDecimal.TEN;
        when(alerts.findAll(any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(alert)));
        when(transactions.findAllById(any())).thenReturn(List.of(transaction));
        AlertController controller = new AlertController(alerts, transactions, hits, lists, audit, listService);
        assertEquals(1, controller.list(null, -1, 200).content().size());
        when(alerts.findByStatus(eq("NEW"), any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(alert)));
        assertEquals(1, controller.list("NEW", 1, 0).content().size());
        when(alerts.findById(99L)).thenReturn(Optional.empty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> controller.detail(99L));

        when(alerts.findById(7L)).thenReturn(Optional.of(alert));
        when(transactions.findById("tx")).thenReturn(Optional.of(transaction));
        when(hits.findByTransactionIdOrderByContributionDesc("tx")).thenReturn(List.of());
        when(transactions.findTop20ByCustomerIdOrderByTxTimeDesc("C1")).thenReturn(List.of(transaction));
        assertEquals("tx", controller.detail(7L).transaction().id);
        controller.assign(7L, auth("ANALYST"));
        assertEquals("IN_REVIEW", alert.status);
        assertEquals("alice", alert.assignedTo);

        alert.status = "IN_REVIEW";
        when(lists.findByListTypeAndEntryTypeAndValue("BLACKLIST", "PAN", "PAN")).thenReturn(Optional.empty());
        AlertController.Resolve body = new AlertController.Resolve("CONFIRMED_FRAUD", "n".repeat(1200), true);
        controller.resolve(7L, body, auth("ANALYST"));
        assertEquals("CONFIRMED_FRAUD", alert.status);
        assertEquals(1000, alert.note.length());
        verify(lists).save(any(ListEntryEntity.class));
        verify(listService).refresh();

        alert.status = "NEW";
        transaction.beneficiaryIban = "DE123";
        transaction.maskedPan = null;
        when(lists.findByListTypeAndEntryTypeAndValue("BLACKLIST", "IBAN", "DE123"))
                .thenReturn(Optional.of(new ListEntryEntity()));
        controller.resolve(7L, new AlertController.Resolve("CONFIRMED_FRAUD", null, true), auth("ANALYST"));
        assertEquals("CONFIRMED_FRAUD", alert.status);
        alert.status = "CONFIRMED_FRAUD";
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.assign(7L, auth("ANALYST")));
    }

    @Test
    void adminControllerCoversRulesListsAndTransactions() {
        RuleConfigEntity rule = new RuleConfigEntity();
        rule.code = "Z";
        RuleConfigEntity rule2 = new RuleConfigEntity();
        rule2.code = "A";
        when(rules.findAll()).thenReturn(List.of(rule, rule2));
        AdminController controller = new AdminController(rules, ruleConfigService, lists, listService,
                transactions, hits, audit);
        assertEquals(List.of("A", "Z"), controller.rules().stream().map(r -> r.code).toList());
        when(rules.findById("Z")).thenReturn(Optional.of(rule));
        AdminController.RuleUpdate update = new AdminController.RuleUpdate(true, 2, 10, 20);
        assertSame(rule, controller.updateRule("Z", update, auth("ADMIN")));
        assertEquals(2, rule.weight);
        verify(ruleConfigService).refresh();
        when(rules.findById("missing")).thenReturn(Optional.empty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.updateRule("missing", update, auth("ADMIN")));

        when(lists.findAll()).thenReturn(List.of());
        assertTrue(controller.lists().isEmpty());
        AdminController.ListInput input = new AdminController.ListInput("BLACKLIST", "IP", "1.2.3.4", "reason");
        when(lists.findByListTypeAndEntryTypeAndValue("BLACKLIST", "IP", "1.2.3.4")).thenReturn(Optional.empty());
        assertEquals("1.2.3.4", controller.addToList(input, auth("ADMIN")).value);
        verify(listService).refresh();
        when(lists.findByListTypeAndEntryTypeAndValue("BLACKLIST", "IP", "1.2.3.4"))
                .thenReturn(Optional.of(new ListEntryEntity()));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.addToList(input, auth("ADMIN")));
        controller.removeFromList(2, auth("ADMIN"));
        verify(lists).deleteById(2L);

        org.springframework.data.domain.Page<TransactionEntity> page = new PageImpl<>(List.of(new TransactionEntity()));
        when(transactions.findAllByOrderByTxTimeDesc(any(PageRequest.class))).thenReturn(page);
        assertEquals(1, controller.recent(-1, 300).size());
        when(transactions.findById("x")).thenReturn(Optional.empty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> controller.transaction("x"));
        TransactionEntity tx = new TransactionEntity();
        tx.id = "x";
        when(transactions.findById("x")).thenReturn(Optional.of(tx));
        when(hits.findByTransactionIdOrderByContributionDesc("x")).thenReturn(List.of());
        assertSame(tx, controller.transaction("x").transaction());
    }

    @Test
    void statsControllerExecutesSummaryAndAllReports() {
        Map<String, Object> totals = Map.of("total", 3, "approved", 1, "review", 1, "declined", 1);
        Map<String, Object> feedback = Map.of("confirmed", 2L, "false_positive", 1L);
        Map<String, Object> cm = Map.of("tp", 2L, "fn", 1L, "fp", 1L, "tn", 4L);
        when(jdbc.queryForMap(anyString(), any())).thenReturn(totals, feedback, cm);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of("status", "NEW")));
        StatsController controller = new StatsController(jdbc);
        Map<String, Object> result = controller.summary(0);
        assertEquals(totals, result.get("totals"));
        assertEquals(2.0 / 3.0, ((Map<?, ?>) result.get("analystFeedback")).get("precision"));
        assertEquals(2.0 / 3.0, ((Map<?, ?>) result.get("groundTruth")).get("precision"));
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        assertTrue(controller.timeseries(3).isEmpty());
        assertTrue(controller.timeseries(4).isEmpty());
        assertTrue(controller.rules(24).isEmpty());
        assertTrue(controller.channels(24).isEmpty());
        assertTrue(controller.scenarios(24).isEmpty());

        when(jdbc.queryForMap(anyString(), any())).thenReturn(totals, Map.of("confirmed", 0L, "false_positive", 0L),
                Map.of("tp", 0L, "fn", 0L, "fp", 0L, "tn", 0L));
        Map<String, Object> empty = controller.summary(999);
        assertNull(((Map<?, ?>) empty.get("analystFeedback")).get("precision"));
        assertNull(((Map<?, ?>) empty.get("groundTruth")).get("precision"));
    }
}
