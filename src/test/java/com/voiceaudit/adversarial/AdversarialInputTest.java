package com.voiceaudit.adversarial;

import com.voiceaudit.engine.AuditEngine;
import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.rules.RuleRegistry;
import com.voiceaudit.rules.TestCalls;
import com.voiceaudit.rules.impl.AbusiveLanguageRule;
import com.voiceaudit.rules.impl.UnauthorisedPromiseRule;
import com.voiceaudit.semantic.NoOpSemanticChecker;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdversarialInputTest {

    private final AuditEngine engine = new AuditEngine(
            new RuleRegistry(TestCalls.POLICY).getRules(),
            new NoOpSemanticChecker(),
            0.65
    );

    @Test
    void catchesObfuscatedProfanityAndTypos() {
        Call dotted = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "This call is being recorded."),
                TestCalls.agent(1, 15, "Don't act like an i.d.i.o.t, f.u.c.k your excuses.")
        ));
        Call elongatedAndLeet = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "This call is being recorded."),
                TestCalls.agent(1, 15, "You are a fuuuucking m0r0n and a sc@mmer.")
        ));
        Call spaced = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "This call is being recorded."),
                TestCalls.agent(1, 15, "You are an i d i o t.")
        ));

        assertThat(engine.audit(dotted, Instant.EPOCH).violations())
                .extracting(v -> v.ruleId()).contains(AbusiveLanguageRule.ID);
        assertThat(engine.audit(elongatedAndLeet, Instant.EPOCH).violations())
                .extracting(v -> v.ruleId()).contains(AbusiveLanguageRule.ID);
        assertThat(engine.audit(spaced, Instant.EPOCH).violations())
                .extracting(v -> v.ruleId()).contains(AbusiveLanguageRule.ID);
    }

    @Test
    void handlesMixedCaseAndUnicodeFullwidthText() {
        Call unicodeCall = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "ＴＨＩＳ ＣＡＬＬ ＩＳ ＢＥＩＮＧ ＲＥＣＯＲＤＥＤ."),
                TestCalls.agent(1, 20, "We can ＷＡＩＶＥ ＴＨＥ ＬＯＡＮ if you pay now.")
        ));
        AuditResult result = engine.audit(unicodeCall, Instant.EPOCH);
        assertThat(result.verdict()).isEqualTo(Verdict.VIOLATION);
        assertThat(result.violations()).extracting(v -> v.ruleId())
                .containsExactly(UnauthorisedPromiseRule.ID);
    }
}
