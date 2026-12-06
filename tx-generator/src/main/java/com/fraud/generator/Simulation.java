package com.fraud.generator;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Motore della simulazione. Ogni 100 ms emette le transazioni "dovute" rispettando il tasso (tps) con un token bucket.
 * La percentuale di frodi e' controllata in modo deterministico: uno scenario di frode viene pianificato solo quando
 * la quota di frodi gia' pianificate e' sotto la percentuale richiesta.
 */
@Service
public class Simulation {

    public enum State { IDLE, WARMUP, RUNNING, DONE }

    private record Pending(long dueMs, long seq, Tx tx) {
    }

    private final Sender sender;
    private final MessageFormatter formatter;
    private final MeterRegistry metrics;

    private Settings settings;
    private State state = State.IDLE;
    private Random rnd;
    private Population population;
    private TxFactory factory;
    private final PriorityQueue<Pending> queue = new PriorityQueue<>(Comparator.comparingLong(Pending::dueMs).thenComparingLong(Pending::seq));
    private long seq;
    private double credit;
    private long lastTickMs;

    private boolean warmedUp;
    private long warmupSent;
    private int warmupRound;
    private int warmupIndex;

    private long scheduledTotal;
    private long scheduledFraud;
    private long sentTotal;
    private long sentFraud;
    private long sentCard;
    private long sentSepa;
    private long runningMs;
    private long errors;
    private final Map<String, Long> byLabel = new TreeMap<>();

    @Autowired
    public Simulation(Sender sender, GeneratorProps props, MeterRegistry metrics) {
        this(sender, props.toSettings(), new MessageFormatter(props.topicCard(), props.topicSepa()), metrics);
        if (props.autostart()) {
            start();
        }
    }

    Simulation(Sender sender, Settings settings, MessageFormatter formatter, MeterRegistry metrics) {
        this.sender = sender;
        this.settings = settings;
        this.formatter = formatter;
        this.metrics = metrics;
        settings.validate();
        rebuild();
    }

    private void rebuild() {
        rnd = new Random(settings.seed() + 1);
        population = new Population(settings.customers(), settings.seed());
        factory = new TxFactory(rnd, population);
        queue.clear();
        warmedUp = false;
        warmupSent = 0;
        warmupRound = 0;
        warmupIndex = 0;
    }

    // ------------------------------------------------------------ controllo

    public synchronized void start() {
        if (state == State.WARMUP || state == State.RUNNING) {
            return;
        }
        if (state == State.DONE) {
            resetCounters();
        }
        state = (!warmedUp && settings.warmupPerCustomer() > 0) ? State.WARMUP : State.RUNNING;
        lastTickMs = System.currentTimeMillis();
    }

    public synchronized void stop() {
        if (state == State.WARMUP || state == State.RUNNING) {
            state = State.IDLE;
        }
    }

    /** Azzera i contatori e la popolazione (il warm-up verra' rifatto al prossimo start). */
    public synchronized void reset() {
        state = State.IDLE;
        resetCounters();
        rebuild();
    }

    public synchronized Settings update(Settings.Patch patch) {
        Settings next = settings.apply(patch);
        boolean popChanged = next.customers() != settings.customers() || next.seed() != settings.seed();
        boolean countChanged = next.totalCount() != settings.totalCount();
        settings = next;
        if (popChanged) {
            boolean wasActive = state == State.WARMUP || state == State.RUNNING;
            state = State.IDLE;
            resetCounters();
            rebuild();
            if (wasActive) {
                start();
            }
        } else if (countChanged && state == State.DONE) {
            state = State.IDLE;
        }
        return settings;
    }

    private void resetCounters() {
        scheduledTotal = 0;
        scheduledFraud = 0;
        sentTotal = 0;
        sentFraud = 0;
        sentCard = 0;
        sentSepa = 0;
        runningMs = 0;
        errors = 0;
        byLabel.clear();
        queue.clear();
        credit = 0;
    }

    // ------------------------------------------------------------ ciclo

    @Scheduled(fixedDelay = 100)
    public void scheduledTick() {
        tick(System.currentTimeMillis());
    }

    synchronized void tick(long nowMs) {
        if (state != State.WARMUP && state != State.RUNNING) {
            lastTickMs = nowMs;
            return;
        }
        long dt = Math.max(0, nowMs - lastTickMs);
        lastTickMs = nowMs;
        double rate = state == State.WARMUP ? settings.warmupTps() : settings.tps();
        credit = Math.min(credit + rate * dt / 1000.0, Math.max(rate * 0.5, 2));
        if (state == State.RUNNING) {
            runningMs += dt;
        }
        Instant now = Instant.ofEpochMilli(nowMs);
        while (credit >= 1 && (state == State.WARMUP || state == State.RUNNING)) {
            if (state == State.WARMUP) {
                warmupStep(now);
            } else if (!runStep(nowMs, now)) {
                break;
            }
        }
    }

    private void warmupStep(Instant now) {
        int rounds = settings.warmupPerCustomer();
        Customer c = population.get(warmupIndex);
        emit(factory.warmup(c, now, warmupRound, rounds, settings.cardPercentage()), true);
        credit -= 1;
        warmupSent++;
        if (++warmupIndex >= population.size) {
            warmupIndex = 0;
            if (++warmupRound >= rounds) {
                warmedUp = true;
                state = State.RUNNING;
            }
        }
    }

    /** @return false se non c'e' piu' nulla da fare in questo tick. */
    private boolean runStep(long nowMs, Instant now) {
        Pending due = queue.peek();
        if (due != null && due.dueMs() <= nowMs) {
            queue.poll();
            emit(due.tx(), false);
            credit -= 1;
            return true;
        }
        long limit = settings.totalCount();
        if (limit > 0 && scheduledTotal >= limit) {
            if (queue.isEmpty()) {
                state = State.DONE;
            }
            return false;
        }
        double target = settings.fraudPercentage() / 100.0 * (scheduledTotal + 1);
        if (scheduledFraud < target && rnd.nextDouble() < 0.5 && !activeScenarios().isEmpty()) {
            List<TxFactory.Step> steps = factory.fraud(pickScenario(), now);
            long room = limit > 0 ? limit - scheduledTotal : Long.MAX_VALUE;
            for (int i = 0; i < steps.size() && i < room; i++) {
                TxFactory.Step s = steps.get(i);
                scheduledTotal++;
                if (s.tx().isFraud()) {
                    scheduledFraud++;
                }
                if (i == 0) {
                    emit(s.tx(), false);
                    credit -= 1;
                } else {
                    queue.add(new Pending(nowMs + s.delayMs(), seq++, s.tx()));
                }
            }
            return true;
        }
        Customer c = population.pickForNormal(rnd, nowMs, settings.cooldownSeconds() * 1000L, now.atZone(TxFactory.ROME).getHour());
        Tx tx = rnd.nextDouble() * 100 < settings.anomalyPercentage() ? factory.anomaly(c, now) : factory.normal(c, now, settings.cardPercentage());
        scheduledTotal++;
        emit(tx, false);
        credit -= 1;
        return true;
    }

    private List<Scenario> activeScenarios() {
        List<Scenario> all = new ArrayList<>();
        for (Scenario s : Scenario.values()) {
            if (settings.scenarios().isEmpty() || settings.scenarios().contains(s.name())) {
                all.add(s);
            }
        }
        return all;
    }

    private Scenario pickScenario() {
        List<Scenario> list = activeScenarios();
        int total = list.stream().mapToInt(s -> s.weight).sum();
        int r = rnd.nextInt(total);
        for (Scenario s : list) {
            r -= s.weight;
            if (r < 0) {
                return s;
            }
        }
        return list.get(0);
    }

    private void emit(Tx tx, boolean warmup) {
        try {
            MessageFormatter.Message m = formatter.format(tx, UUID.randomUUID().toString());
            sender.send(m.topic(), m.key(), m.json());
        } catch (RuntimeException e) {
            errors++;
            return;
        }
        if (warmup) {
            return;
        }
        sentTotal++;
        if (tx.isFraud()) {
            sentFraud++;
        }
        if (tx.kind() == Tx.Kind.SEPA) {
            sentSepa++;
        } else {
            sentCard++;
        }
        byLabel.merge(tx.label(), 1L, Long::sum);
        metrics.counter("generator.sent", "kind", tx.kind().name(), "fraud", String.valueOf(tx.isFraud())).increment();
    }

    // ------------------------------------------------------------ stato

    public synchronized Map<String, Object> status() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("state", state);
        m.put("settings", settings);
        m.put("sentTotal", sentTotal);
        m.put("sentFraud", sentFraud);
        m.put("sentNormal", sentTotal - sentFraud);
        m.put("sentCard", sentCard);
        m.put("sentSepa", sentSepa);
        m.put("fraudPercentageActual", sentTotal == 0 ? 0.0 : Math.round(10000.0 * sentFraud / sentTotal) / 100.0);
        m.put("actualTps", runningMs == 0 ? 0.0 : Math.round(10.0 * sentTotal / (runningMs / 1000.0)) / 10.0);
        m.put("warmupSent", warmupSent);
        m.put("warmupTotal", (long) settings.warmupPerCustomer() * settings.customers());
        m.put("queued", queue.size());
        m.put("errors", errors);
        m.put("byLabel", new TreeMap<>(byLabel));
        m.put("scenarios", Scenario.names());
        return m;
    }
}
