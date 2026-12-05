package com.voiceaudit.rules.impl;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyConfig.CallingHoursPolicy;
import com.voiceaudit.rules.Rule;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Ensures calls start within permitted local calling hours in the customer's timezone.
 */
public class CallingHoursRule implements Rule {

    public static final String ID = "CALLING_HOURS";

    private final LocalTime windowStart;
    private final LocalTime windowEnd;

    public CallingHoursRule(CallingHoursPolicy policy) {
        this.windowStart = LocalTime.parse(policy.start());
        this.windowEnd = LocalTime.parse(policy.end());
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Severity severity() {
        return Severity.HIGH;
    }

    @Override
    public List<Violation> check(Call call) {
        ZoneId zone = ZoneId.of(call.timezone());
        ZonedDateTime localStart = ZonedDateTime.ofInstant(call.startedAtUtc(), zone);
        LocalTime localTime = localStart.toLocalTime();

        if (isAllowed(localTime)) {
            return List.of();
        }
        String evidence = "localStart=" + localStart.toLocalDateTime() + " (" + zone.getId() + ")";
        String explanation = "Call initiated at " + localTime + " in " + zone.getId()
                + ", outside permitted hours [" + windowStart + ", " + windowEnd + ")";
        return List.of(new Violation(ID, severity(), evidence, -1, explanation));
    }

    private boolean isAllowed(LocalTime time) {
        if (windowStart.isBefore(windowEnd)) {
            return !time.isBefore(windowStart) && time.isBefore(windowEnd);
        }
        return !time.isBefore(windowStart) || time.isBefore(windowEnd);
    }
}
