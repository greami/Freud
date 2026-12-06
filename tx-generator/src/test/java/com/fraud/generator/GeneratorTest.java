package com.fraud.generator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeneratorTest {

    private record Sent(String topic, String key, String json) {
    }

    private static Settings settings(double fraudPct, long total) {
        return new Settings(fraudPct, 1000, total, 500, 70, 4, 0, 1000, 180, 7, List.of());
    }

    private static List<Sent> run(Settings s) {
        List<Sent> out = new ArrayList<>();
        Simulation sim = new Simulation((t, k, j) -> out.add(new Sent(t, k, j)), s, new MessageFormatter("c", "s"), new SimpleMeterRegistry());
        sim.start();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 20000 && !"DONE".equals(sim.status().get("state").toString()); i++) {
            now += 100;
            sim.tick(now);
        }
        return out;
    }

    @Test
    void generatesExactCountWithRequestedFraudShare() throws Exception {
        List<Sent> sent = run(settings(10, 3000));
        assertEquals(3000, sent.size());
        ObjectMapper m = new ObjectMapper();
        long fraud = sent.stream().filter(x -> x.json().contains("\"testLabel\":\"FRAUD")).count();
        double pct = 100.0 * fraud / sent.size();
        assertTrue(pct > 8 && pct < 12, "fraud pct = " + pct);
        for (Sent s : sent) {
            JsonNode n = m.readTree(s.json());
            if (s.topic().equals("c")) {
                assertEquals(38, n.get("de43").asText().length());
                assertEquals(12, n.get("de4").asText().length());
            } else {
                assertTrue(Iban.isValid(n.at("/Document/FIToFICstmrCdtTrf/CdtTrfTxInf/CdtrAcct/Id/IBAN").asText()));
                assertTrue(Iban.isValid(n.at("/Document/FIToFICstmrCdtTrf/CdtTrfTxInf/DbtrAcct/Id/IBAN").asText()));
            }
        }
    }

    @Test
    void zeroFraudProducesOnlyLegitimate() {
        assertTrue(run(settings(0, 500)).stream().noneMatch(x -> x.json().contains("FRAUD")));
    }

    @Test
    void ibanCheckDigitsAreValid() {
        Random r = new Random(1);
        for (String c : Iban.countries()) {
            assertTrue(Iban.isValid(Iban.generate(c, r)), c);
        }
    }

    @Test
    void rejectsInvalidSettings() {
        Settings s = settings(5, 10);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> s.apply(new Settings.Patch(150.0, null, null, null, null, null, null, null, null, null, null)));
    }
}
