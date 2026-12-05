package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Violation;
import com.voiceaudit.rules.impl.CallingHoursRule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CallingHoursRuleTest {

    private final CallingHoursRule rule = new CallingHoursRule(TestCalls.POLICY.callingHours());

    @Test
    void allowsCallAt1859AndRejectsAt1901LocalTime() {
        Instant at1859Ist = ZonedDateTime.of(2026, 6, 15, 18, 59, 0, 0, ZoneId.of("Asia/Kolkata")).toInstant();
        Instant at1901Ist = ZonedDateTime.of(2026, 6, 15, 19, 1, 0, 0, ZoneId.of("Asia/Kolkata")).toInstant();

        assertThat(rule.check(callAt("Asia/Kolkata", at1859Ist))).isEmpty();

        List<Violation> violations = rule.check(callAt("Asia/Kolkata", at1901Ist));
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).ruleId()).isEqualTo(CallingHoursRule.ID);
    }

    @Test
    void checksWindowStartAndMidnightEdges() {
        Instant at0759 = ZonedDateTime.of(2026, 6, 15, 7, 59, 59, 0, ZoneId.of("Asia/Kolkata")).toInstant();
        Instant at0800 = ZonedDateTime.of(2026, 6, 15, 8, 0, 0, 0, ZoneId.of("Asia/Kolkata")).toInstant();
        Instant atMidnight = ZonedDateTime.of(2026, 6, 15, 0, 0, 0, 0, ZoneId.of("Asia/Kolkata")).toInstant();

        assertThat(rule.check(callAt("Asia/Kolkata", at0759))).hasSize(1);
        assertThat(rule.check(callAt("Asia/Kolkata", at0800))).isEmpty();
        assertThat(rule.check(callAt("Asia/Kolkata", atMidnight))).hasSize(1);
    }

    @Test
    void handlesDstTransitionInCustomerTimezone() {
        // America/New_York EDT (UTC-4) in summer vs EST (UTC-5) in winter: 23:30 UTC is 19:30 EDT (violation) vs 18:30 EST (clean)
        Instant summerUtc2330 = Instant.parse("2026-07-15T23:30:00Z");
        Instant winterUtc2330 = Instant.parse("2026-01-15T23:30:00Z");

        assertThat(rule.check(callAt("America/New_York", summerUtc2330))).hasSize(1);
        assertThat(rule.check(callAt("America/New_York", winterUtc2330))).isEmpty();
    }

    private Call callAt(String tz, Instant startedAt) {
        return new Call("c1", "cust-1", tz, startedAt, 60, false, List.of());
    }
}
