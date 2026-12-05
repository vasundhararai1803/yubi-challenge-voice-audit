package com.voiceaudit.pipeline;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceaudit.engine.AuditEngine;
import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Violation;
import com.voiceaudit.store.CallEntity;
import com.voiceaudit.store.CallRepository;
import com.voiceaudit.store.ViolationEntity;
import com.voiceaudit.store.ViolationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Audits calls with {@link AuditEngine} and persists call + violations atomically
 * with idempotent duplicate suppression.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditEngine auditEngine;
    private final CallRepository callRepository;
    private final ViolationRepository violationRepository;
    private final TransactionTemplate transactionTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public AuditService(
            AuditEngine auditEngine,
            CallRepository callRepository,
            ViolationRepository violationRepository,
            TransactionTemplate transactionTemplate,
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper) {
        this.auditEngine = auditEngine;
        this.callRepository = callRepository;
        this.violationRepository = violationRepository;
        this.transactionTemplate = transactionTemplate;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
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
            log.debug("Batch hit duplicate call_id constraint, falling back to single idempotent writes");
            for (int i = 0; i < validCalls.size(); i++) {
                persistSingleIdempotently(validCalls.get(i), validResults.get(i));
            }
        }
        return results;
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
        } catch (DataIntegrityViolationException duplicate) {
            log.debug("Duplicate delivery suppressed for call {}", call.id());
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
            String transcriptJson = serializeTranscript(call);
            callArgs.add(new Object[]{
                    call.id(),
                    safeStr(call.customerId(), "unknown"),
                    safeStr(call.timezone(), "UTC"),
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
                        call.id(),
                        v.ruleId(),
                        v.severity().name(),
                        v.evidence(),
                        v.utteranceIndex(),
                        v.explanation()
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
                call.id(),
                safeStr(call.customerId(), "unknown"),
                safeStr(call.timezone(), "UTC"),
                call.startedAtUtc() != null ? call.startedAtUtc() : Instant.EPOCH,
                call.durationSeconds(),
                call.customerOnDncList(),
                result.verdict(),
                result.semanticScore(),
                result.auditedAt(),
                serializeTranscript(call)
        );
    }

    private ViolationEntity toViolationEntity(String callId, Violation v) {
        return new ViolationEntity(callId, v.ruleId(), v.severity(), v.evidence(), v.utteranceIndex(), v.explanation());
    }

    private String serializeTranscript(Call call) {
        try {
            return objectMapper.writeValueAsString(call.utterances() != null ? call.utterances() : List.of());
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private String safeStr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
