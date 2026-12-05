package com.voiceaudit.model;

import java.time.Instant;
import java.util.List;

/**
 * Immutable call payload submitted for policy and invariant auditing.
 */
public record Call(
        String id,
        String customerId,
        String timezone,
        Instant startedAtUtc,
        int durationSeconds,
        boolean customerOnDncList,
        List<Utterance> utterances
) {
}
