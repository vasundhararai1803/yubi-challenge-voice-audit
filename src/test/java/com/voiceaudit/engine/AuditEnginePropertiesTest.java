package com.voiceaudit.engine;

import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.RuleRegistry;
import com.voiceaudit.rules.TestCalls;
import com.voiceaudit.semantic.NoOpSemanticChecker;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class AuditEnginePropertiesTest {

    private static final List<Rule> RULES = new RuleRegistry(TestCalls.POLICY).getRules();

    @Property(tries = 100)
    void cleanRequiresZeroViolationsAndNoRuleFailures(@ForAll("calls") Call call) {
        AuditEngine engine = new AuditEngine(RULES, new NoOpSemanticChecker(), 0.65);
        AuditResult result = engine.audit(call, Instant.EPOCH);
        if (result.verdict() == Verdict.CLEAN) {
            assertThat(result.violations()).isEmpty();
        }
        if (!result.violations().isEmpty()) {
            assertThat(result.verdict()).isEqualTo(Verdict.VIOLATION);
        }
    }

    @Property(tries = 100)
    void outputIsInvariantToRuleExecutionOrder(@ForAll("calls") Call call, @ForAll long seed) {
        List<Rule> shuffled = new ArrayList<>(RULES);
        Collections.shuffle(shuffled, new Random(seed));

        AuditEngine original = new AuditEngine(RULES, new NoOpSemanticChecker(), 0.65);
        AuditEngine reordered = new AuditEngine(shuffled, new NoOpSemanticChecker(), 0.65);

        assertThat(reordered.audit(call, Instant.EPOCH))
                .isEqualTo(original.audit(call, Instant.EPOCH));
    }

    @Provide
    Arbitrary<Call> calls() {
        Arbitrary<String> tz = Arbitraries.of("Asia/Kolkata", "America/New_York", "Europe/London", "UTC");
        Arbitrary<Instant> started = Arbitraries.integers().between(0, 86_399)
                .map(sec -> Instant.parse("2026-06-15T00:00:00Z").plusSeconds(sec));
        Arbitrary<Boolean> dnc = Arbitraries.of(true, false);
        Arbitrary<List<Utterance>> utterances = Arbitraries.integers().between(0, 5)
                .flatMap(count -> {
                    List<Arbitrary<Utterance>> list = new ArrayList<>();
                    for (int i = 0; i < count; i++) {
                        int idx = i;
                        Arbitrary<Speaker> sp = Arbitraries.of(Speaker.AGENT, Speaker.CUSTOMER);
                        Arbitrary<Integer> offset = Arbitraries.integers().between(1, 90);
                        Arbitrary<String> txt = Arbitraries.of(
                                "This call is being recorded.",
                                "Please pay your EMI on time.",
                                "You are an idiot.",
                                "I will not threaten you.",
                                "Stop calling me immediately.",
                                "We can waive the loan today.",
                                "I cannot waive the loan."
                        );
                        list.add(Combinators.combine(sp, offset, txt)
                                .as((s, o, t) -> new Utterance(idx, s, o, t)));
                    }
                    return Combinators.combine(list).as(l -> l);
                });

        return Combinators.combine(tz, started, dnc, utterances)
                .as((z, st, d, u) -> new Call("prop-" + st.getEpochSecond(), "cust", z, st, 120, d, u));
    }
}
