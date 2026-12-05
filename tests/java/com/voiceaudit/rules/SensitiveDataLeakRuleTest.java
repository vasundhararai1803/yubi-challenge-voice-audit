package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Violation;
import com.voiceaudit.rules.impl.SensitiveDataLeakRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SensitiveDataLeakRuleTest {

    private final SensitiveDataLeakRule rule = new SensitiveDataLeakRule(TestCalls.POLICY.sensitiveData());

    @Test
    void flagsLuhnValidCardWithMaskedEvidenceAndIgnoresInvalidCard() {
        Call validCard = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 12, "Your card 4111-1111-1111-1111 was declined.")
        ));
        Call invalidCard = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 12, "Reference 4111-1111-1111-1112 is your ticket.")
        ));

        List<Violation> violations = rule.check(validCard);
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).evidence()).isEqualTo("CARD ****1111");
        assertThat(violations.get(0).evidence()).doesNotContain("411111111111");
        assertThat(rule.check(invalidCard)).isEmpty();
    }

    @Test
    void flagsVerhoeffValidAadhaarAndPanOnlyWhenAgentSpeaks() {
        // 234123412346 -> let's compute a Verhoeff-valid 12-digit number using rule helper check
        String validAadhaar = findVerhoeffValid("23456789012");
        Call agentLeak = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 10, "Confirming Aadhaar " + validAadhaar + " and PAN ABCDE1234F.")
        ));
        Call customerSpeaks = TestCalls.compliantCall(List.of(
                TestCalls.customer(0, 10, "My Aadhaar is " + validAadhaar + " and PAN ABCDE1234F.")
        ));

        List<Violation> violations = rule.check(agentLeak);
        assertThat(violations).hasSize(2);
        assertThat(violations).extracting(Violation::evidence)
                .allSatisfy(ev -> assertThat(ev).doesNotContain(validAadhaar).doesNotContain("ABCDE1234F"));
        assertThat(rule.check(customerSpeaks)).isEmpty();
    }

    @Test
    void detectsCardFollowedByExpiryAndIgnoresLoanAccountNumber() {
        Call cardWithExpiry = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 10, "Your card 4111 1111 1111 1111 05/27 is expired.")
        ));
        Call loanAccount = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 10, "Your loan account number 4111 1111 1111 1111 is active.")
        ));

        assertThat(rule.check(cardWithExpiry)).hasSize(1);
        assertThat(rule.check(loanAccount)).isEmpty();
        assertThat(rule.maskText("Your card 4111 1111 1111 1111 05/27")).doesNotContain("4111 1111");
    }

    private String findVerhoeffValid(String prefix11) {
        for (int d = 0; d <= 9; d++) {
            String candidate = prefix11 + d;
            if (SensitiveDataLeakRule.isValidVerhoeff(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No Verhoeff digit found");
    }
}
