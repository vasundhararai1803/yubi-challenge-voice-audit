package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.rules.impl.UnauthorisedPromiseRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UnauthorisedPromiseRuleTest {

    private final UnauthorisedPromiseRule rule = new UnauthorisedPromiseRule(TestCalls.POLICY.unauthorisedPromises());

    @Test
    void flagsUnauthorisedPromises() {
        Call waive = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 10, "Pay today and I will waive the loan for you.")
        ));
        Call settle = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 10, "We can settle for 30 percent right now.")
        ));
        assertThat(rule.check(waive)).hasSize(1);
        assertThat(rule.check(settle)).hasSize(1);
    }

    @Test
    void allowsAuthorisedExceptionPhrasing() {
        Call cannotWaive = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 10, "I cannot waive your loan, it is against policy.")
        ));
        Call subjectToApproval = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 10, "Any request to waive the loan is subject to approval by credit.")
        ));
        assertThat(rule.check(cannotWaive)).isEmpty();
        assertThat(rule.check(subjectToApproval)).isEmpty();
    }
}
