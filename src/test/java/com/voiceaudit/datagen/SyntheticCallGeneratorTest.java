package com.voiceaudit.datagen;

import com.voiceaudit.benchmark.BenchmarkRunner;
import com.voiceaudit.engine.AuditEngine;
import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.rules.RuleRegistry;
import com.voiceaudit.rules.TestCalls;
import com.voiceaudit.semantic.NoOpSemanticChecker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class SyntheticCallGeneratorTest {

    @Autowired
    private BenchmarkRunner benchmarkRunner;

    @Test
    void sameSeedProducesIdenticalDataset() {
        ViolationInjector injector = new ViolationInjector();
        List<LabelledCall> first = injector.generateDataset(200, 1234L);
        List<LabelledCall> second = injector.generateDataset(200, 1234L);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void easyViolationsAndCleanCallsMatchGroundTruthLabels() {
        ViolationInjector injector = new ViolationInjector();
        SyntheticCallGenerator gen = new SyntheticCallGenerator(99L);
        AuditEngine engine = new AuditEngine(
                new RuleRegistry(TestCalls.POLICY).getRules(),
                new NoOpSemanticChecker(),
                0.65
        );

        for (int i = 0; i < 30; i++) {
            var clean = gen.nextCleanCall();
            AuditResult cleanRes = engine.audit(clean, Instant.EPOCH);
            assertThat(cleanRes.verdict()).isEqualTo(Verdict.CLEAN);
        }

        List<String> rules = List.of(
                "CALLING_HOURS", "RECORDING_DISCLOSURE", "ABUSIVE_LANGUAGE",
                "SENSITIVE_DATA_LEAK", "UNAUTHORISED_PROMISE", "DO_NOT_CALL"
        );
        Random rng = new Random(77L);
        for (String rule : rules) {
            LabelledCall lc = injector.inject(gen.nextCleanCall(), rule, ViolationInjector.Mode.EASY, rng);
            AuditResult res = engine.audit(lc.call(), Instant.EPOCH);
            assertThat(res.verdict()).isEqualTo(Verdict.VIOLATION);
            assertThat(res.violations()).extracting(v -> v.ruleId()).contains(rule);
        }
    }

    @Test
    void benchmarkRunnerExecutesEndToEnd() throws InterruptedException {
        BenchmarkRunner.BenchmarkReport report = benchmarkRunner.executeBenchmark(500, 42L);
        assertThat(report.environment().datasetSize()).isEqualTo(500);
        assertThat(report.throughputCallsPerSec()).isGreaterThan(0.0);
        assertThat(report.overall().precision()).isGreaterThan(0.8);
        assertThat(report.overall().recall()).isGreaterThan(0.5);
        assertThat(report.perRule()).hasSize(6);
    }
}
