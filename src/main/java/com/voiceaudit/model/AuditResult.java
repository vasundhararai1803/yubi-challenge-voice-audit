package com.voiceaudit.model;

import java.time.Instant;
import java.util.List;

/**
 * Complete deterministic audit outcome for a single call.
 */
public record AuditResult(
        String callId,
        Verdict verdict,
        List<Violation> violations,
        Double semanticScore,
        Instant auditedAt
) {
}
