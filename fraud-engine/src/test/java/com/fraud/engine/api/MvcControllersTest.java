package com.fraud.engine.api;

import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.persistence.AlertEntity;
import com.fraud.engine.persistence.RuleConfigEntity;
import com.fraud.engine.persistence.Repositories.AlertRepository;
import com.fraud.engine.persistence.Repositories.AuditRepository;
import com.fraud.engine.persistence.Repositories.ListEntryRepository;
import com.fraud.engine.persistence.Repositories.RuleConfigRepository;
import com.fraud.engine.persistence.Repositories.RuleHitRepository;
import com.fraud.engine.persistence.Repositories.TransactionRepository;
import com.fraud.engine.persistence.Repositories.UserRepository;
import com.fraud.engine.scoring.ListService;
import com.fraud.engine.scoring.RuleConfigService;
import com.fraud.engine.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MvcControllersTest {
    private static FraudProperties props() {
        return new FraudProperties(new FraudProperties.Topics("card", "sepa", "dlq", "decisions"),
                new FraudProperties.Thresholds(40, 70, 15),
                new FraudProperties.Security("12345678901234567890123456789012", 2, false, "admin", "analyst"));
    }

    @Test
    void authEndpointsUseHttpJsonAndCookies() throws Exception {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        com.fraud.engine.persistence.UserEntity user = new com.fraud.engine.persistence.UserEntity();
        user.username = "alice";
        user.passwordHash = "hash";
        user.role = "ANALYST";
        when(users.findById("alice")).thenReturn(Optional.of(user));
        when(encoder.matches("pw", "hash")).thenReturn(true);
        AuthController controller = new AuthController(users, encoder, new JwtService(props()), props());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content("{\"username\":\"alice\",\"password\":\"pw\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(header().string("Set-Cookie", containsString("FRAUD_SESSION=")));
        mvc.perform(post("/api/auth/logout"))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
    }

    @Test
    void alertAdminAndStatsEndpointsUseSpringMvcBindings() throws Exception {
        AlertRepository alerts = mock(AlertRepository.class);
        TransactionRepository transactions = mock(TransactionRepository.class);
        RuleHitRepository hits = mock(RuleHitRepository.class);
        ListEntryRepository lists = mock(ListEntryRepository.class);
        AuditRepository audit = mock(AuditRepository.class);
        ListService listService = mock(ListService.class);
        AlertEntity alert = new AlertEntity();
        alert.id = 1L;
        alert.transactionId = "tx";
        when(alerts.findAll(any(org.springframework.data.domain.Pageable.class))).thenReturn(new PageImpl<>(List.of(alert)));
        when(transactions.findAllById(any())).thenReturn(List.of());
        MockMvc alertMvc = MockMvcBuilders.standaloneSetup(
                new AlertController(alerts, transactions, hits, lists, audit, listService)).build();
        alertMvc.perform(get("/api/alerts").param("page", "-1").param("size", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].alert.id").value(1));

        RuleConfigRepository ruleRepo = mock(RuleConfigRepository.class);
        RuleConfigEntity rule = new RuleConfigEntity();
        rule.code = "VELOCITY";
        when(ruleRepo.findAll()).thenReturn(List.of(rule));
        AdminController admin = new AdminController(ruleRepo, mock(RuleConfigService.class), lists,
                listService, transactions, hits, audit);
        MockMvc adminMvc = MockMvcBuilders.standaloneSetup(admin).build();
        adminMvc.perform(get("/api/rules")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("VELOCITY"));

        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        MockMvc statsMvc = MockMvcBuilders.standaloneSetup(new StatsController(jdbc)).build();
        statsMvc.perform(get("/api/stats/timeseries").param("hours", "2"))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
    }
}
