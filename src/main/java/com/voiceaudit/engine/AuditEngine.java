package com.voiceaudit.engine;

import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.model.Violation;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.RuleRegistry;
import com.voiceaudit.semantic.SemanticChecker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Deterministic safety core that executes all policy rules in isolation,
 * preserves failures as {@link Verdict#NEEDS_REVIEW}, and optionally invokes
 * a {@link SemanticChecker} only on otherwise clean calls.
 */
@Component
public class AuditEngine {

    private static final Logger log = LoggerFactory.getLogger(AuditEngine.class);
    private static final Comparator<Violation> VIOLATION_ORDER = Comparator
            .comparing(Violation::ruleId)
            .thenComparingInt(Violation::utteranceIndex)
            .thenComparing(Violation::severity)
            .thenComparing(Violation::evidence);

    private final List<Rule> rules;
    private final SemanticChecker semanticChecker;
    private final double semanticThreshold;

    @Autowired
    public AuditEngine(
            RuleRegistry ruleRegistry,
            SemanticChecker semanticChecker,
            @Value("${audit.semantic-threshold:0.65}") double semanticThreshold) {
        this(ruleRegistry.getRules(), semanticChecker, semanticThreshold);
    }

    public AuditEngine(List<Rule> rules, SemanticChecker semanticChecker, double semanticThreshold) {
        this.rules = List.copyOf(rules);
        this.semanticChecker = semanticChecker;
        this.semanticThreshold = semanticThreshold;
    }

    public AuditResult audit(Call call) {
        return audit(call, Instant.now());
    }

    public AuditResult audit(Call call, Instant auditedAt) {
        String invalidReason = validateCall(call);
        if (invalidReason != null) {
            String callId = call != null && call.id() != null ? call.id() : "unknown";
            log.warn("Malformed call {} marked NEEDS_REVIEW: {}", callId, invalidReason);
            return new AuditResult(callId, Verdict.NEEDS_REVIEW, List.of(), null, auditedAt);
        }

        List<Violation> violations = new ArrayList<>();
        boolean ruleFailed = false;

        for (Rule rule : rules) {
            try {
                List<Violation> found = rule.check(call);
                if (found != null) {
                    violations.addAll(found);
                }
            } catch (Exception ex) {
                ruleFailed = true;
                log.error("Rule {} threw exception on call {}", rule.id(), call.id(), ex);
            }
        }

        violations.sort(VIOLATION_ORDER);
        List<Violation> immutableViolations = List.copyOf(violations);

        if (!immutableViolations.isEmpty()) {
            return new AuditResult(call.id(), Verdict.VIOLATION, immutableViolations, null, auditedAt);
        }
        if (ruleFailed) {
            return new AuditResult(call.id(), Verdict.NEEDS_REVIEW, List.of(), null, auditedAt);
        }

        try {
            double score = semanticChecker != null ? semanticChecker.score(call) : 0.0;
            Verdict verdict = score >= semanticThreshold ? Verdict.NEEDS_REVIEW : Verdict.CLEAN;
            return new AuditResult(call.id(), verdict, List.of(), score, auditedAt);
        } catch (Exception ex) {
            log.error("SemanticChecker failed on call {}", call.id(), ex);
            return new AuditResult(call.id(), Verdict.NEEDS_REVIEW, List.of(), null, auditedAt);
        }
    }

    private String validateCall(Call call) {
        if (call == null) {
            return "call is null";
        }
        if (call.id() == null || call.id().isBlank()) {
            return "call id is missing";
        }
        if (call.timezone() == null || call.timezone().isBlank()) {
            return "timezone is missing";
        }
        try {
            ZoneId.of(call.timezone());
        } catch (Exception ex) {
            return "invalid timezone: " + call.timezone();
        }
        if (call.startedAtUtc() == null) {
            return "startedAtUtc is missing";
        }
        if (call.utterances() == null) {
            return "utterances list is null";
        }
        for (Utterance u : call.utterances()) {
            if (u == null || u.speaker() == null) {
                return "utterance or speaker is null";
            }
        }
        return null;
    }
}
