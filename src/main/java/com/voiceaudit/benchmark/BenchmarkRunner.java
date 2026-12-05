package com.voiceaudit.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voiceaudit.datagen.LabelledCall;
import com.voiceaudit.datagen.ViolationInjector;
import com.voiceaudit.pipeline.CallQueue;
import com.voiceaudit.pipeline.WorkerPool;
import com.voiceaudit.rules.impl.AbusiveLanguageRule;
import com.voiceaudit.rules.impl.CallingHoursRule;
import com.voiceaudit.rules.impl.DoNotCallRule;
import com.voiceaudit.rules.impl.RecordingDisclosureRule;
import com.voiceaudit.rules.impl.SensitiveDataLeakRule;
import com.voiceaudit.rules.impl.UnauthorisedPromiseRule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * End-to-end throughput, latency, and precision/recall benchmark runner
 * triggered via {@code --benchmark}.
 */
@Component
public class BenchmarkRunner implements ApplicationRunner {

    private static final List<String> RULE_IDS = List.of(
            CallingHoursRule.ID,
            RecordingDisclosureRule.ID,
            AbusiveLanguageRule.ID,
            SensitiveDataLeakRule.ID,
            UnauthorisedPromiseRule.ID,
            DoNotCallRule.ID
    );

    private final CallQueue callQueue;
    private final WorkerPool workerPool;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ApplicationContext context;
    private final int defaultCalls;
    private final long defaultSeed;
    private final Path metricsPath;

    public BenchmarkRunner(
            CallQueue callQueue,
            WorkerPool workerPool,
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            ApplicationContext context,
            @Value("${audit.benchmark.calls:100000}") int defaultCalls,
            @Value("${audit.benchmark.seed:42}") long defaultSeed,
            @Value("${audit.metrics-file:target/latest-metrics.json}") String metricsFile) {
        this.callQueue = callQueue;
        this.workerPool = workerPool;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.context = context;
        this.defaultCalls = defaultCalls;
        this.defaultSeed = defaultSeed;
        this.metricsPath = Path.of(metricsFile);
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!args.containsOption("benchmark")) {
            return;
        }
        int totalCalls = defaultCalls;
        long seed = defaultSeed;
        String schema = jdbcTemplate.queryForObject("SELECT current_schema()", String.class);
        if ("public".equalsIgnoreCase(schema) && !args.containsOption("allow-public-schema")) {
            throw new IllegalStateException("Refusing to benchmark in the 'public' schema, which holds real audit data. "
                    + "Point the datasource at a separate schema (e.g. ?currentSchema=benchmark, as `make run` does), "
                    + "or pass --allow-public-schema to override.");
        }
        BenchmarkReport report = executeBenchmark(totalCalls, seed);
        printReport(report);
        saveReport(report);
        if (!args.containsOption("keep-alive")) {
            int exitCode = SpringApplication.exit(context, () -> 0);
            System.exit(exitCode);
        }
    }

    public BenchmarkReport executeBenchmark(int totalCalls, long seed) throws InterruptedException {
        ViolationInjector injector = new ViolationInjector();
        List<LabelledCall> dataset = injector.generateDataset(totalCalls, seed);

        // Remove only rows left by a previous run of this same dataset (ids are deterministic per seed),
        // never the whole table. Violations go with their call via ON DELETE CASCADE.
        jdbcTemplate.batchUpdate("DELETE FROM calls WHERE call_id = ?",
                dataset.stream().map(lc -> new Object[]{lc.call().id()}).toList());

        Map<String, Long> enqueueTimeNs = new ConcurrentHashMap<>(totalCalls);
        long[] latenciesNs = new long[totalCalls];
        AtomicInteger latencyIdx = new AtomicInteger(0);

        workerPool.setCompletionListener((call, workerTimeNs) -> {
            Long enqueued = enqueueTimeNs.remove(call.id());
            if (enqueued != null) {
                int idx = latencyIdx.getAndIncrement();
                if (idx < latenciesNs.length) {
                    latenciesNs[idx] = Math.max(0L, System.nanoTime() - enqueued);
                }
            }
        });

        long wallStartNs = System.nanoTime();
        for (LabelledCall lc : dataset) {
            enqueueTimeNs.put(lc.call().id(), System.nanoTime());
            callQueue.enqueue(lc.call());
        }
        workerPool.awaitIdle(Duration.ofMinutes(3));
        long wallElapsedNs = System.nanoTime() - wallStartNs;
        workerPool.setCompletionListener(null);

        int measured = Math.min(latencyIdx.get(), latenciesNs.length);
        long[] sorted = Arrays.copyOf(latenciesNs, measured);
        Arrays.sort(sorted);

        double wallSeconds = wallElapsedNs / 1_000_000_000.0;
        double throughput = wallSeconds > 0 ? totalCalls / wallSeconds : 0.0;
        double p50Ms = percentileMs(sorted, 0.50);
        double p95Ms = percentileMs(sorted, 0.95);
        double p99Ms = percentileMs(sorted, 0.99);

        Map<String, Set<String>> predicted = loadPredictedViolationsFromDb();
        EvalMetrics eval = evaluate(dataset, predicted);

        EnvironmentInfo env = new EnvironmentInfo(
                Runtime.getRuntime().availableProcessors(),
                System.getProperty("java.version"),
                Runtime.getRuntime().maxMemory() / (1024 * 1024),
                seed,
                totalCalls,
                workerPool.getWorkerCount()
        );

        return new BenchmarkReport(
                true,
                Instant.now().toString(),
                env,
                round2(wallSeconds),
                round2(throughput),
                round2(p50Ms),
                round2(p95Ms),
                round2(p99Ms),
                eval.overall(),
                eval.confusion(),
                eval.perRule()
        );
    }

    private Map<String, Set<String>> loadPredictedViolationsFromDb() {
        Map<String, Set<String>> predicted = new HashMap<>();
        jdbcTemplate.query("SELECT call_id, rule_id FROM violations", rs -> {
            String callId = rs.getString(1);
            String ruleId = rs.getString(2);
            predicted.computeIfAbsent(callId, k -> new HashSet<>()).add(ruleId);
        });
        return predicted;
    }

    private EvalMetrics evaluate(List<LabelledCall> dataset, Map<String, Set<String>> predicted) {
        Map<String, long[]> ruleCounts = new LinkedHashMap<>();
        for (String rule : RULE_IDS) {
            ruleCounts.put(rule, new long[3]); // [tp, fp, fn]
        }

        long callTp = 0;
        long callFp = 0;
        long callFn = 0;
        long callTn = 0;

        for (LabelledCall lc : dataset) {
            Set<String> expected = lc.expectedViolations();
            Set<String> actual = predicted.getOrDefault(lc.call().id(), Set.of());

            boolean expPos = !expected.isEmpty();
            boolean actPos = !actual.isEmpty();
            if (expPos && actPos) callTp++;
            else if (!expPos && actPos) callFp++;
            else if (expPos) callFn++;
            else callTn++;

            for (String rule : RULE_IDS) {
                boolean e = expected.contains(rule);
                boolean a = actual.contains(rule);
                long[] c = ruleCounts.get(rule);
                if (e && a) c[0]++;
                else if (!e && a) c[1]++;
                else if (e) c[2]++;
            }
        }

        Map<String, RuleScore> perRule = new LinkedHashMap<>();
        for (var entry : ruleCounts.entrySet()) {
            long[] c = entry.getValue();
            perRule.put(entry.getKey(), toScore(c[0], c[1], c[2]));
        }

        RuleScore overall = toScore(callTp, callFp, callFn);
        ConfusionSummary confusion = new ConfusionSummary(callTp, callFp, callFn, callTn);
        return new EvalMetrics(overall, confusion, perRule);
    }

    private RuleScore toScore(long tp, long fp, long fn) {
        double p = (tp + fp) == 0 ? 1.0 : (double) tp / (tp + fp);
        double r = (tp + fn) == 0 ? 1.0 : (double) tp / (tp + fn);
        double f1 = (p + r) == 0 ? 0.0 : 2.0 * p * r / (p + r);
        return new RuleScore(tp, fp, fn, round4(p), round4(r), round4(f1));
    }

    private double percentileMs(long[] sortedNs, double pct) {
        if (sortedNs.length == 0) return 0.0;
        int idx = Math.min(sortedNs.length - 1, (int) Math.ceil(pct * sortedNs.length) - 1);
        return sortedNs[Math.max(0, idx)] / 1_000_000.0;
    }

    private void saveReport(BenchmarkReport report) throws Exception {
        if (metricsPath.getParent() != null) {
            Files.createDirectories(metricsPath.getParent());
        }
        objectMapper.writeValue(metricsPath.toFile(), report);
    }

    private void printReport(BenchmarkReport r) {
        System.out.println("\n================ VOICE AUDIT BENCHMARK ================");
        System.out.printf("Env: cpus=%d | java=%s | heap=%dMB | workers=%d | seed=%d | calls=%d%n",
                r.environment().cpus(), r.environment().jvm(), r.environment().maxHeapMb(),
                r.environment().workers(), r.environment().seed(), r.environment().datasetSize());
        System.out.printf("Perf: wall=%.2fs | throughput=%.1f calls/s | p50=%.2fms p95=%.2fms p99=%.2fms%n",
                r.wallSeconds(), r.throughputCallsPerSec(), r.p50LatencyMs(), r.p95LatencyMs(), r.p99LatencyMs());
        System.out.printf("Overall: precision=%.4f | recall=%.4f | F1=%.4f | confusion(TP=%d FP=%d FN=%d TN=%d)%n",
                r.overall().precision(), r.overall().recall(), r.overall().f1(),
                r.confusion().tp(), r.confusion().fp(), r.confusion().fn(), r.confusion().tn());
        System.out.println("Per-rule metrics:");
        System.out.printf("%-24s %7s %7s %7s %9s %9s %9s%n",
                "RULE", "TP", "FP", "FN", "PREC", "RECALL", "F1");
        r.perRule().forEach((rule, s) -> System.out.printf("%-24s %7d %7d %7d %9.4f %9.4f %9.4f%n",
                rule, s.tp(), s.fp(), s.fn(), s.precision(), s.recall(), s.f1()));
        System.out.println("=======================================================\n");
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static double round4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private record EvalMetrics(RuleScore overall, ConfusionSummary confusion, Map<String, RuleScore> perRule) {}
    public record EnvironmentInfo(int cpus, String jvm, long maxHeapMb, long seed, int datasetSize, int workers) {}
    public record RuleScore(long tp, long fp, long fn, double precision, double recall, double f1) {}
    public record ConfusionSummary(long tp, long fp, long fn, long tn) {}
    public record BenchmarkReport(
            boolean available,
            String timestamp,
            EnvironmentInfo environment,
            double wallSeconds,
            double throughputCallsPerSec,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs,
            RuleScore overall,
            ConfusionSummary confusion,
            Map<String, RuleScore> perRule
    ) {}
}
