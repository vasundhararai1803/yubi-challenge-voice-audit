package com.voiceaudit.pipeline;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceaudit.engine.AuditEngine;
import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyLoader;
import com.voiceaudit.rules.impl.SensitiveDataLeakRule;
import com.voiceaudit.store.CallEntity;
import com.voiceaudit.store.CallRepository;
import com.voiceaudit.store.DeadLetterEntity;
import com.voiceaudit.store.DeadLetterRepository;
import com.voiceaudit.store.ViolationEntity;
import com.voiceaudit.store.ViolationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Audits calls with {@link AuditEngine}, masks sensitive data in transcripts,
 * persists call + violations atomically with idempotent duplicate suppression,
 * and routes unrecoverable failures to a dead-letter store.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditEngine auditEngine;
    private final SensitiveDataLeakRule masker;
    private final CallRepository callRepository;
    private final ViolationRepository violationRepository;
    private final DeadLetterRepository deadLetterRepository;
    private final TransactionTemplate transactionTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Path dlqFallbackPath;

    public AuditService(
            AuditEngine auditEngine,
            PolicyLoader policyLoader,
            CallRepository callRepository,
            ViolationRepository violationRepository,
            DeadLetterRepository deadLetterRepository,
            TransactionTemplate transactionTemplate,
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            @Value("${audit.dead-letter-file:target/dlq-fallback.jsonl}") String dlqFallbackFile) {
        this.auditEngine = auditEngine;
        this.masker = new SensitiveDataLeakRule(policyLoader.getConfig().sensitiveData());
        this.callRepository = callRepository;
        this.violationRepository = violationRepository;
        this.deadLetterRepository = deadLetterRepository;
        this.transactionTemplate = transactionTemplate;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.dlqFallbackPath = Path.of(dlqFallbackFile);
    }

    public AuditResult process(Call call) {
        AuditResult result = auditEngine.audit(call);
        if (call == null || call.id() == null || call.id().isBlank()) {
            return result;
        }
        persistSingleIdempotently(call, result);
        return result;
    }

    public List<AuditResult> processBatch(List<Call> calls) {
        if (calls == null || calls.isEmpty()) {
            return List.of();
        }
        if (calls.size() == 1) {
            return List.of(process(calls.get(0)));
        }

        List<AuditResult> results = new ArrayList<>(calls.size());
        List<Call> validCalls = new ArrayList<>(calls.size());
        List<AuditResult> validResults = new ArrayList<>(calls.size());

        for (Call call : calls) {
            AuditResult res = auditEngine.audit(call);
            results.add(res);
            if (call != null && call.id() != null && !call.id().isBlank()) {
                validCalls.add(call);
                validResults.add(res);
            }
        }
        if (validCalls.isEmpty()) {
            return results;
        }

        try {
            persistBatchAtomically(validCalls, validResults);
        } catch (DataIntegrityViolationException ex) {
            if (!isUniqueViolation(ex)) {
                throw ex;
            }
            log.debug("Batch hit duplicate call_id constraint, falling back to single idempotent writes");
            for (int i = 0; i < validCalls.size(); i++) {
                persistSingleIdempotently(validCalls.get(i), validResults.get(i));
            }
        }
        return results;
    }

    public void sendToDeadLetter(Call call, Exception cause) {
        String callId = call != null ? call.id() : "unknown";
        String payload = serializeCallMasked(call);
        String errorMessage = cause != null && cause.getMessage() != null
                ? cause.getMessage()
                : String.valueOf(cause);
        try {
            deadLetterRepository.save(new DeadLetterEntity(callId, payload, errorMessage, Instant.now()));
            log.error("Sent call {} to dead_letter_calls: {}", callId, errorMessage);
        } catch (Exception dlqEx) {
            log.error("Failed writing call {} to dead_letter_calls, appending to {}", callId, dlqFallbackPath, dlqEx);
            writeDlqFallback(callId, payload, errorMessage);
        }
    }

    private void persistSingleIdempotently(Call call, AuditResult result) {
        if (callRepository.existsById(call.id())) {
            return;
        }
        try {
            transactionTemplate.executeWithoutResult(status -> {
                CallEntity callEntity = toCallEntity(call, result);
                callRepository.save(callEntity);
                if (!result.violations().isEmpty()) {
                    List<ViolationEntity> violationEntities = result.violations().stream()
                            .map(v -> toViolationEntity(call.id(), v))
                            .toList();
                    violationRepository.saveAll(violationEntities);
                }
            });
        } catch (DataIntegrityViolationException ex) {
            if (isUniqueViolation(ex) || callRepository.existsById(call.id())) {
                log.debug("Duplicate delivery suppressed for call {}", call.id());
                return;
            }
            throw ex;
        }
    }

    private void persistBatchAtomically(List<Call> calls, List<AuditResult> results) {
        List<String> ids = calls.stream().map(Call::id).distinct().toList();
        Set<String> existing = new HashSet<>();
        for (CallEntity entity : callRepository.findAllById(ids)) {
            existing.add(entity.getCallId());
        }

        List<Object[]> callArgs = new ArrayList<>();
        List<Object[]> violationArgs = new ArrayList<>();
        Set<String> seenInBatch = new HashSet<>(existing);

        for (int i = 0; i < calls.size(); i++) {
            Call call = calls.get(i);
            AuditResult result = results.get(i);
            if (!seenInBatch.add(call.id())) {
                continue;
            }
            String transcriptJson = serializeMaskedTranscript(call);
            callArgs.add(new Object[]{
                    sanitizeNul(call.id()),
                    sanitizeNul(safeStr(call.customerId(), "unknown")),
                    sanitizeNul(safeStr(call.timezone(), "UTC")),
                    Timestamp.from(call.startedAtUtc() != null ? call.startedAtUtc() : Instant.EPOCH),
                    call.durationSeconds(),
                    call.customerOnDncList(),
                    result.verdict().name(),
                    result.semanticScore(),
                    Timestamp.from(result.auditedAt()),
                    transcriptJson
            });
            for (Violation v : result.violations()) {
                violationArgs.add(new Object[]{
                        sanitizeNul(call.id()),
                        v.ruleId(),
                        v.severity().name(),
                        sanitizeNul(masker.maskText(v.evidence())),
                        v.utteranceIndex(),
                        sanitizeNul(v.explanation())
                });
            }
        }

        if (callArgs.isEmpty()) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.batchUpdate(
                    """
                    INSERT INTO calls (call_id, customer_id, timezone, started_at, duration,
                                       customer_on_dnc_list, verdict, semantic_score, audited_at, transcript)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    callArgs
            );
            if (!violationArgs.isEmpty()) {
                jdbcTemplate.batchUpdate(
                        """
                        INSERT INTO violations (id, call_id, rule_id, severity, evidence, utterance_index, explanation)
                        VALUES (nextval('violation_seq'), ?, ?, ?, ?, ?, ?)
                        """,
                        violationArgs
                );
            }
        });
    }

    private CallEntity toCallEntity(Call call, AuditResult result) {
        return new CallEntity(
                sanitizeNul(call.id()),
                sanitizeNul(safeStr(call.customerId(), "unknown")),
                sanitizeNul(safeStr(call.timezone(), "UTC")),
                call.startedAtUtc() != null ? call.startedAtUtc() : Instant.EPOCH,
                call.durationSeconds(),
                call.customerOnDncList(),
                result.verdict(),
                result.semanticScore(),
                result.auditedAt(),
                serializeMaskedTranscript(call)
        );
    }

    private ViolationEntity toViolationEntity(String callId, Violation v) {
        return new ViolationEntity(
                sanitizeNul(callId),
                v.ruleId(),
                v.severity(),
                sanitizeNul(masker.maskText(v.evidence())),
                v.utteranceIndex(),
                sanitizeNul(v.explanation())
        );
    }

    private String serializeMaskedTranscript(Call call) {
        try {
            List<Utterance> masked = masker.maskTranscript(call.utterances());
            return sanitizeNul(objectMapper.writeValueAsString(masked));
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private String serializeCallMasked(Call call) {
        if (call == null) {
            return "{}";
        }
        try {
            Call maskedCall = new Call(
                    call.id(), call.customerId(), call.timezone(),
                    call.startedAtUtc(), call.durationSeconds(),
                    call.customerOnDncList(), masker.maskTranscript(call.utterances())
            );
            return sanitizeNul(objectMapper.writeValueAsString(maskedCall));
        } catch (JsonProcessingException e) {
            return "{\"id\":\"" + safeStr(call.id(), "unknown") + "\"}";
        }
    }

    private void writeDlqFallback(String callId, String payload, String errorMessage) {
        try {
            if (dlqFallbackPath.getParent() != null) {
                Files.createDirectories(dlqFallbackPath.getParent());
            }
            String line = objectMapper.writeValueAsString(java.util.Map.of(
                    "callId", safeStr(callId, "unknown"),
                    "failedAt", Instant.now().toString(),
                    "error", safeStr(errorMessage, "unknown"),
                    "payload", payload
            )) + "\n";
            Files.writeString(dlqFallbackPath, line,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception fileEx) {
            log.error("Unable to write DLQ fallback for call {}; payload follows: {}", callId, payload, fileEx);
        }
    }

    private static boolean isUniqueViolation(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private static String sanitizeNul(String value) {
        return value == null ? null : value.replace("\u0000", "");
    }

    private static String safeStr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
