package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.policy.PolicyConfig;
import com.voiceaudit.policy.PolicyLoader;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Concise factory helpers for building synthetic test calls.
 */
public final class TestCalls {

    public static final PolicyConfig POLICY = PolicyLoader.load(Path.of("config/policy.yaml"));
    public static final Instant DAYTIME_KOLKATA_UTC = Instant.parse("2026-06-15T05:00:00Z"); // 10:30 IST

    private TestCalls() {
    }

    public static Call compliantCall(List<Utterance> utterances) {
        return new Call(
                UUID.randomUUID().toString(),
                "cust-1",
                "Asia/Kolkata",
                DAYTIME_KOLKATA_UTC,
                120,
                false,
                utterances
        );
    }

    public static Utterance agent(int index, int offsetSeconds, String text) {
        return new Utterance(index, Speaker.AGENT, offsetSeconds, text);
    }

    public static Utterance customer(int index, int offsetSeconds, String text) {
        return new Utterance(index, Speaker.CUSTOMER, offsetSeconds, text);
    }
}
