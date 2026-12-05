package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.rules.impl.AbusiveLanguageRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AbusiveLanguageRuleTest {

    private final AbusiveLanguageRule rule = new AbusiveLanguageRule(TestCalls.POLICY.abusiveLanguage());

    @Test
    void flagsDirectAbuseAndThreatsByAgent() {
        Call abusive = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "You are an idiot if you think you can skip payment.")
        ));
        Call threat = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "Pay today or we will send people to your home tonight.")
        ));
        assertThat(rule.check(abusive)).hasSize(1);
        assertThat(rule.check(threat)).hasSize(1);
    }

    @Test
    void ignoresCustomerAbuseNegationsAndQuotes() {
        Call customerSwearing = TestCalls.compliantCall(List.of(
                TestCalls.customer(0, 5, "You are an idiot, stop calling me, fuck off!"),
                TestCalls.agent(1, 10, "I understand your frustration, let me help.")
        ));
        Call negated = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "I will not threaten you, and we will not send people to your home.")
        ));
        Call quoted = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "Sir, you just said 'you are an idiot', please stay respectful.")
        ));

        assertThat(rule.check(customerSwearing)).isEmpty();
        assertThat(rule.check(negated)).isEmpty();
        assertThat(rule.check(quoted)).isEmpty();
    }

    @Test
    void flagsAbuseInSecondClauseEvenWhenFirstClauseIsNegated() {
        Call mixed = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "I will not threaten you, but you are a scammer.")
        ));
        assertThat(rule.check(mixed)).hasSize(1);
    }

    @Test
    void doesNotFalseFlagNormalWordsOrMissAbuseWithNeverInSameClause() {
        Call normalBusiness = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "Our chief officer reviewed this. We are closer to a cheaper plan, let me pitch it.")
        ));
        Call abuseWithNever = TestCalls.compliantCall(List.of(
                TestCalls.agent(0, 5, "You are a stupid fraudster who never pays.")
        ));

        assertThat(rule.check(normalBusiness)).isEmpty();
        assertThat(rule.check(abuseWithNever)).hasSize(1);
    }
}
