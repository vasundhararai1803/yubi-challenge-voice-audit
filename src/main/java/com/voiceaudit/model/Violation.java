package com.voiceaudit.model;

/**
 * Specific policy breach observed during call auditing.
 */
public record Violation(
        String ruleId,
        Severity severity,
        String evidence,
        int utteranceIndex,
        String explanation
) {
}
