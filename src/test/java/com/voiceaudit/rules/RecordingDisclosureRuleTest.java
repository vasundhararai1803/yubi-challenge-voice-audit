package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Violation;
import com.voiceaudit.rules.impl.RecordingDisclosureRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecordingDisclosureRuleTest {

    private final RecordingDisclosureRule rule = new RecordingDisclosureRule(TestCalls.POLICY.recordingDisclosure());

    @Test
    void allowsDisclosureAt30Seconds() {
        Call call = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "Hello, calling from Yubi collections."),
                TestCalls.agent(1, 30, "Please note this call is being recorded for quality.")
        ));
        assertThat(rule.check(call)).isEmpty();
    }

    @Test
    void flagsLateDisclosureAt31Seconds() {
        Call call = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "Hello, calling from Yubi collections."),
                TestCalls.agent(1, 31, "Please note this call is being recorded.")
        ));
        List<Violation> violations = rule.check(call);
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).utteranceIndex()).isEqualTo(1);
        assertThat(violations.get(0).explanation()).contains("31s");
    }

    @Test
    void flagsMissingDisclosureEvenIfCustomerMentionsRecording() {
        Call call = TestCalls.compliantCall(List.of(
                TestCalls.customer(0, 4, "Is this call being recorded?"),
                TestCalls.agent(1, 10, "Let us discuss your overdue loan account.")
        ));
        assertThat(rule.check(call)).hasSize(1);
    }
}
