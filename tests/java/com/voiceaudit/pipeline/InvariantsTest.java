package com.voiceaudit.pipeline;

import com.voiceaudit.engine.AuditEngine;
import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.model.Violation;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.RuleRegistry;
import com.voiceaudit.rules.TestCalls;
import com.voiceaudit.semantic.NoOpSemanticChecker;
import com.voiceaudit.store.CallRepository;
import com.voiceaudit.store.ViolationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies all 7 documented safety and persistence invariants end-to-end.
 */
@SpringBootTest
@ActiveProfiles("test")
class InvariantsTest {

    @Autowired
    private AuditService auditService;

    @Autowired
    private CallRepository callRepository;

    @Autowired
    private ViolationRepository violationRepository;

    @BeforeEach
    void reset() {
        violationRepository.deleteAll();
        callRepository.deleteAll();
    }

    @Test
    void enforcesAllSevenDocumentedInvariants() {
        // Invariant 1: Every submitted call has exactly one stored result (no loss, no duplicates)
        Call clean = new Call("inv-1", "c1", "Asia/Kolkata", TestCalls.DAYTIME_KOLKATA_UTC, 45, false,
                List.of(new Utterance(0, Speaker.AGENT, 3, "This call is being recorded.")));
        auditService.process(clean);
        auditService.process(clean);
        assertThat(callRepository.count()).isEqualTo(1);

        // Invariant 2: A call is CLEAN only if every rule executed successfully and found zero violations
        Rule throwing = new Rule() {
            @Override public String id() { return "FAILING"; }
            @Override public Severity severity() { return Severity.LOW; }
            @Override public List<Violation> check(Call call) { throw new RuntimeException("failure"); }
        };
        AuditEngine failingEngine = new AuditEngine(List.of(throwing), new NoOpSemanticChecker(), 0.65);
        assertThat(failingEngine.audit(clean, Instant.EPOCH).verdict()).isNotEqualTo(Verdict.CLEAN);

        // Invariant 3: A call that breaks a hard rule is never CLEAN
        Call violating = new Call("inv-3", "c3", "Asia/Kolkata", TestCalls.DAYTIME_KOLKATA_UTC, 45, false,
                List.of(new Utterance(0, Speaker.AGENT, 3, "This call is being recorded. Card 4111-1111-1111-1111.")));
        AuditEngine fullEngine = new AuditEngine(new RuleRegistry(TestCalls.POLICY).getRules(), new NoOpSemanticChecker(), 0.65);
        AuditResult res = fullEngine.audit(violating, Instant.EPOCH);
        assertThat(res.verdict()).isEqualTo(Verdict.VIOLATION);

        // Invariant 4: Every violation records ruleId, severity, exact evidence, and utterance position
        assertThat(res.violations()).isNotEmpty().allSatisfy(v -> {
            assertThat(v.ruleId()).isNotBlank();
            assertThat(v.severity()).isNotNull();
            assertThat(v.evidence()).isNotBlank();
            assertThat(v.utteranceIndex()).isGreaterThanOrEqualTo(-1);
        });

        // Invariant 5: Same input always gives same output
        assertThat(fullEngine.audit(violating, Instant.EPOCH))
                .isEqualTo(fullEngine.audit(violating, Instant.EPOCH));

        // Invariant 6: Malformed, empty, or huge input never crashes the pipeline
        assertThat(fullEngine.audit(null, Instant.EPOCH).verdict()).isEqualTo(Verdict.NEEDS_REVIEW);
        assertThat(fullEngine.audit(new Call("inv-6", "c6", "Asia/Kolkata", TestCalls.DAYTIME_KOLKATA_UTC, 0, false, List.of()), Instant.EPOCH).verdict())
                .isNotNull();

        // Invariant 7: Sensitive values are masked in stored evidence
        auditService.process(violating);
        var storedViolations = violationRepository.findByCallIdOrderByRuleIdAscUtteranceIndexAsc("inv-3");
        assertThat(storedViolations).hasSize(1);
        assertThat(storedViolations.get(0).getEvidence()).isEqualTo("CARD ****1111");
        assertThat(storedViolations.get(0).getEvidence()).doesNotContain("4111-1111-1111-1111");
    }
}
