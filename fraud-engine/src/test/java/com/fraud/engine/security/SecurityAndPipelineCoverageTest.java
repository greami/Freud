package com.fraud.engine.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fraud.engine.FraudEngineApplication;
import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.kafka.TransactionListener;
import com.fraud.engine.model.Channel;
import com.fraud.engine.model.Decision;
import com.fraud.engine.model.Transaction;
import com.fraud.engine.persistence.Repositories.UserRepository;
import com.fraud.engine.persistence.UserEntity;
import com.fraud.engine.profile.ProfileService;
import com.fraud.engine.profile.ProfileSnapshot;
import com.fraud.engine.scoring.ResultStore;
import com.fraud.engine.scoring.ScoringService;
import com.fraud.engine.scoring.TransactionProcessor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.web.filter.OncePerRequestFilter;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SecurityAndPipelineCoverageTest {
    private static final Instant NOW = Instant.parse("2026-11-29T14:00:00Z");

    private static FraudProperties props() {
        return new FraudProperties(new FraudProperties.Topics("card-topic", "sepa-topic", "dlq", "decision-topic"),
                new FraudProperties.Thresholds(40, 70, 15),
                new FraudProperties.Security("12345678901234567890123456789012", 2, false, "admin", "analyst"));
    }

    private static Transaction tx() {
        return new Transaction("id", Channel.CARD_POS, "TEST", "C1", "PAN", BigDecimal.TEN, BigDecimal.TEN,
                "EUR", "IT", "Shop", "5411", "term", "device", "1.1.1.1", null, null, true, NOW, null, null);
    }

    @AfterEach
    void clearSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void jwtIssuesParsesAndRejectsBadSecretsOrTokens() {
        JwtService jwt = new JwtService(props());
        assertEquals(java.time.Duration.ofHours(2), jwt.ttl());
        String token = jwt.issue("alice", "ADMIN");
        Claims claims = jwt.parse(token);
        assertEquals("alice", claims.getSubject());
        assertEquals("ADMIN", claims.get("role"));
        assertThrows(Exception.class, () -> jwt.parse(token + "bad"));
        FraudProperties weak = new FraudProperties(props().topics(), props().thresholds(),
                new FraudProperties.Security("short", 1, false, "a", "b"));
        assertThrows(IllegalStateException.class, () -> new JwtService(weak));
    }

    @Test
    void jwtCookieFilterHandlesSafeUnsafeMissingValidAndInvalidRequests() throws Exception {
        JwtService jwt = new JwtService(props());
        JwtCookieFilter filter = new JwtCookieFilter(jwt);
        MockHttpServletRequest outside = new MockHttpServletRequest("GET", "/health");
        assertTrue(filter.shouldNotFilter(outside));
        MockHttpServletRequest unsafe = new MockHttpServletRequest("POST", "/api/x");
        MockHttpServletResponse forbidden = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        filter.doFilter(unsafe, forbidden, chain);
        assertEquals(403, forbidden.getStatus());
        verifyNoInteractions(chain);

        MockHttpServletRequest safe = new MockHttpServletRequest("GET", "/api/x");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(safe, response, chain);
        verify(chain).doFilter(safe, response);
        reset(chain);
        MockHttpServletRequest valid = new MockHttpServletRequest("POST", "/api/x");
        valid.addHeader("X-Requested-With", "fraud-ui");
        valid.setCookies(new jakarta.servlet.http.Cookie(JwtService.COOKIE, jwt.issue("bob", "ANALYST")));
        filter.doFilter(valid, new MockHttpServletResponse(), chain);
        assertEquals("bob", org.springframework.security.core.context.SecurityContextHolder.getContext()
                .getAuthentication().getName());
        reset(chain);
        MockHttpServletRequest invalid = new MockHttpServletRequest("GET", "/api/x");
        invalid.setCookies(new jakarta.servlet.http.Cookie(JwtService.COOKIE, "bad"));
        filter.doFilter(invalid, new MockHttpServletResponse(), chain);
        verify(chain).doFilter(eq(invalid), any());
    }

    @Test
    void userSeederCreatesOnlyMissingUsers() throws Exception {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(users.existsById("admin")).thenReturn(false);
        when(users.existsById("analyst")).thenReturn(true);
        when(encoder.encode("admin")).thenReturn("hash");
        new UserSeeder(users, encoder, props()).run(new DefaultApplicationArguments());
        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(users).save(captor.capture());
        assertEquals("admin", captor.getValue().username);
        assertEquals("ADMIN", captor.getValue().role);
        verify(encoder).encode("admin");
        verify(encoder, never()).encode("analyst");
    }

    @Test
    void transactionListenerChoosesParserByTopic() {
        var card = mock(com.fraud.engine.parser.Iso8583Parser.class);
        var sepa = mock(com.fraud.engine.parser.Iso20022Parser.class);
        TransactionProcessor processor = mock(TransactionProcessor.class);
        when(card.parse("c")).thenReturn(tx());
        when(sepa.parse("s")).thenReturn(tx());
        TransactionListener listener = new TransactionListener(card, sepa, processor, props());
        listener.onMessage(new ConsumerRecord<>("card-topic", 0, 0, "k", "c"));
        listener.onMessage(new ConsumerRecord<>("sepa-topic", 0, 0, "k", "s"));
        verify(card).parse("c");
        verify(sepa).parse("s");
        verify(processor, times(2)).process(any());
    }

    @Test
    void transactionProcessorHandlesDuplicateSuccessAndPublishFailure() throws Exception {
        ProfileService profiles = mock(ProfileService.class);
        ScoringService scoring = mock(ScoringService.class);
        ResultStore store = mock(ResultStore.class);
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        ProfileSnapshot profile = ProfileSnapshot.empty("C1");
        ScoringService.Result result = new ScoringService.Result(20, Decision.APPROVE, List.of());
        when(store.exists("id")).thenReturn(false);
        when(profiles.snapshot(any())).thenReturn(profile);
        when(scoring.score(any(), same(profile))).thenReturn(result);
        TransactionProcessor processor = new TransactionProcessor(profiles, scoring, store, kafka, props(),
                metrics, new ObjectMapper());
        processor.process(tx());
        verify(store).save(eq(tx()), eq(result), anyInt());
        verify(profiles).update(tx(), Decision.APPROVE);
        verify(kafka).send(eq("decision-topic"), eq("C1"), contains("\"APPROVE\""));
        when(store.exists("id")).thenReturn(true);
        processor.process(tx());
        verify(store, times(1)).save(any(), any(), anyInt());

        ObjectMapper failing = mock(ObjectMapper.class);
        when(failing.writeValueAsString(any())).thenThrow(new RuntimeException("down"));
        TransactionProcessor broken = new TransactionProcessor(profiles, scoring, store, kafka, props(), metrics, failing);
        when(store.exists("id")).thenReturn(false);
        broken.process(tx());
        verify(store, times(2)).save(any(), any(), anyInt());
    }

    @Test
    void applicationAndSecurityBeansAreConstructed() throws Exception {
        SecurityConfig security = new SecurityConfig();
        assertNotNull(security.passwordEncoder().encode("password"));
        HttpSecurity http = mock(HttpSecurity.class, RETURNS_DEEP_STUBS);
        JwtCookieFilter filter = new JwtCookieFilter(new JwtService(props()));
        when(http.build()).thenReturn(mock(DefaultSecurityFilterChain.class));
        assertNotNull(security.chain(http, filter));
    }
}
