package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.rules.impl.DoNotCallRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DoNotCallRuleTest {

    private final DoNotCallRule rule = new DoNotCallRule(TestCalls.POLICY.doNotCall());

    @Test
    void flagsCallWhenCustomerOnDncList() {
        Call call = new Call("c1", "cust-1", "Asia/Kolkata", TestCalls.DAYTIME_KOLKATA_UTC, 60, true, List.of());
        assertThat(rule.check(call)).hasSize(1);
    }

    @Test
    void flagsAgentContinuingPitchAfterStopCallingRequest() {
        Call violationCall = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 4, "This call is being recorded."),
                TestCalls.customer(1, 10, "Please stop calling me and remove my number."),
                TestCalls.agent(2, 16, "Before you go, you must make a payment for the overdue amount today.")
        ));
        Call politeCloseCall = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 4, "This call is being recorded."),
                TestCalls.customer(1, 10, "Do not call me again."),
                TestCalls.agent(2, 15, "Understood, I am adding you to our opt-out list. Goodbye.")
        ));

        assertThat(rule.check(violationCall)).hasSize(1);
        assertThat(rule.check(violationCall).get(0).utteranceIndex()).isEqualTo(2);
        assertThat(rule.check(politeCloseCall)).isEmpty();

        Call ringMeCall = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 4, "This call is being recorded."),
                TestCalls.customer(1, 10, "Please don't ring me anymore."),
                TestCalls.agent(2, 16, "Before you go, you must pay today.")
        ));
        assertThat(rule.check(ringMeCall)).hasSize(1);
    }
}
