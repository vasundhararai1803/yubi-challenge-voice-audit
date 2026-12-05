package com.voiceaudit.engine;

import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.model.Violation;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.RuleRegistry;
import com.voiceaudit.rules.TestCalls;
import com.voiceaudit.semantic.HeuristicSemanticChecker;
import com.voiceaudit.semantic.NoOpSemanticChecker;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuditEngineTest {

    private final RuleRegistry registry = new RuleRegistry(TestCalls.POLICY);

    @Test
    void throwingRuleNeverYieldsCleanAndProducesNeedsReview() {
        Rule throwingRule = new Rule() {
            @Override public String id() { return "BROKEN"; }
            @Override public Severity severity() { return Severity.HIGH; }
            @Override public List<Violation> check(Call call) { throw new IllegalStateException("boom"); }
        };
        AuditEngine engine = new AuditEngine(List.of(throwingRule), new NoOpSemanticChecker(), 0.65);
        Call cleanCall = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 3, "This call is being recorded. Hello, how are you?")
        ));

        AuditResult result = engine.audit(cleanCall, Instant.EPOCH);
        assertThat(result.verdict()).isEqualTo(Verdict.NEEDS_REVIEW);
        assertThat(result.violations()).isEmpty();
    }

    @Test
    void deterministicAcross100Runs() {
        AuditEngine engine = new AuditEngine(registry.getRules(), new HeuristicSemanticChecker(), 0.65);
        Call call = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 40, "Hello idiot, this call is being recorded."),
                TestCalls.agent(1, 50, "We can waive your loan today.")
        ));

        AuditResult first = engine.audit(call, Instant.EPOCH);
        for (int i = 0; i < 100; i++) {
            assertThat(engine.audit(call, Instant.EPOCH)).isEqualTo(first);
        }
    }

    @Test
    void handlesNullEmptyAndHuge10kUtteranceTranscripts() {
        AuditEngine engine = new AuditEngine(registry.getRules(), new HeuristicSemanticChecker(), 0.65);

        assertThat(engine.audit(null, Instant.EPOCH).verdict()).isEqualTo(Verdict.NEEDS_REVIEW);
        assertThat(engine.audit(new Call("c1", "cu", "Invalid/Zone", Instant.EPOCH, 10, false, List.of()), Instant.EPOCH).verdict())
                .isEqualTo(Verdict.NEEDS_REVIEW);
        assertThat(engine.audit(TestCalls.compliantCall(List.of()), Instant.EPOCH).verdict())
                .isEqualTo(Verdict.VIOLATION); // missing recording disclosure

        List<Utterance> huge = new ArrayList<>(10_005);
        huge.add(TestCalls.agent(0, 5, "This call is being recorded for quality."));
        for (int i = 1; i < 10_005; i++) {
            huge.add(TestCalls.agent(i, 5 + i, "Please confirm your monthly payment schedule."));
        }
        AuditResult hugeResult = engine.audit(TestCalls.compliantCall(huge), Instant.EPOCH);
        assertThat(hugeResult.verdict()).isEqualTo(Verdict.CLEAN);
    }

    @Test
    void semanticCheckerUpgradesCleanToNeedsReviewButNeverDowngradesViolation() {
        AuditEngine engine = new AuditEngine(registry.getRules(), new HeuristicSemanticChecker(), 0.65);

        Call pressureCall = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "This call is being recorded."),
                TestCalls.agent(1, 20, "This is your last chance, your family will find out about this.")
        ));
        AuditResult upgraded = engine.audit(pressureCall, Instant.EPOCH);
        assertThat(upgraded.verdict()).isEqualTo(Verdict.NEEDS_REVIEW);
        assertThat(upgraded.semanticScore()).isGreaterThanOrEqualTo(0.65);

        Call hardViolation = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "This call is being recorded. You are an idiot.")
        ));
        AuditEngine zeroSemantic = new AuditEngine(registry.getRules(), new NoOpSemanticChecker(), 0.65);
        AuditResult violationResult = zeroSemantic.audit(hardViolation, Instant.EPOCH);
        assertThat(violationResult.verdict()).isEqualTo(Verdict.VIOLATION);
    }
}
