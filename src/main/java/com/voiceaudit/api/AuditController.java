package com.voiceaudit.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.pipeline.CallQueue;
import com.voiceaudit.store.CallEntity;
import com.voiceaudit.store.CallRepository;
import com.voiceaudit.store.ViolationEntity;
import com.voiceaudit.store.ViolationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * REST endpoints for validating, enqueueing, and querying audited calls.
 */
@RestController
@RequestMapping("/api/calls")
public class AuditController {

    private static final int MAX_ID_LENGTH = 128;
    private static final int MAX_TZ_LENGTH = 64;
    private static final int MAX_BATCH_SIZE = 1000;

    private final CallQueue callQueue;
    private final CallRepository callRepository;
    private final ViolationRepository violationRepository;
    private final ObjectMapper objectMapper;

    public AuditController(
            CallQueue callQueue,
            CallRepository callRepository,
            ViolationRepository violationRepository,
            ObjectMapper objectMapper) {
        this.callQueue = callQueue;
        this.callRepository = callRepository;
        this.violationRepository = violationRepository;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> submitCall(@RequestBody(required = false) Call call) throws InterruptedException {
        String error = validateCall(call);
        if (error != null) {
            return ResponseEntity.badRequest().body(Map.of("error", error));
        }
        Call normalized = ensureCallId(call);
        if (!callQueue.offer(normalized, 2000)) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Audit queue is full, try again later"));
        }
        return ResponseEntity.accepted().body(Map.of("accepted", 1, "callId", normalized.id()));
    }

    @PostMapping("/batch")
    public ResponseEntity<Map<String, Object>> submitBatch(@RequestBody(required = false) List<Call> calls) throws InterruptedException {
        if (calls == null || calls.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Batch must not be empty"));
        }
        if (calls.size() > MAX_BATCH_SIZE) {
            return ResponseEntity.badRequest().body(Map.of("error", "Batch size exceeds limit of " + MAX_BATCH_SIZE));
        }
        List<Call> normalizedBatch = new ArrayList<>(calls.size());
        for (int i = 0; i < calls.size(); i++) {
            String error = validateCall(calls.get(i));
            if (error != null) {
                return ResponseEntity.badRequest().body(Map.of("error", "Item " + i + ": " + error));
            }
            normalizedBatch.add(ensureCallId(calls.get(i)));
        }

        int accepted = 0;
        for (Call normalized : normalizedBatch) {
            if (!callQueue.offer(normalized, 2000)) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of("error", "Audit queue is full", "accepted", accepted));
            }
            accepted++;
        }
        return ResponseEntity.accepted().body(Map.of("accepted", accepted));
    }

    @GetMapping
    public Map<String, Object> listCalls(
            @RequestParam(required = false) Verdict verdict,
            @RequestParam(required = false) String ruleId,
            @RequestParam(required = false) Severity severity,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int clampedSize = Math.min(Math.max(size, 1), 100);
        String cleanRuleId = (ruleId != null && !ruleId.isBlank()) ? ruleId.trim() : null;
        Page<CallEntity> resultPage = callRepository.findFiltered(
                verdict, cleanRuleId, severity, PageRequest.of(Math.max(page, 0), clampedSize));

        List<String> callIds = resultPage.getContent().stream().map(CallEntity::getCallId).toList();
        Map<String, List<ViolationEntity>> violationsByCall = callIds.isEmpty()
                ? Map.of()
                : violationRepository.findByCallIdIn(callIds).stream()
                        .collect(Collectors.groupingBy(ViolationEntity::getCallId));

        List<CallSummaryDto> items = resultPage.getContent().stream().map(c -> {
            List<ViolationEntity> vs = violationsByCall.getOrDefault(c.getCallId(), List.of());
            List<String> rules = vs.stream().map(ViolationEntity::getRuleId).distinct().sorted().toList();
            Severity maxSeverity = vs.stream()
                    .map(ViolationEntity::getSeverity)
                    .max(Comparator.comparingInt(Enum::ordinal))
                    .orElse(null);
            return new CallSummaryDto(
                    c.getCallId(),
                    c.getCustomerId(),
                    c.getTimezone(),
                    c.getStartedAt(),
                    c.getAuditedAt(),
                    c.getDuration(),
                    c.getVerdict(),
                    rules,
                    maxSeverity,
                    vs.size()
            );
        }).toList();

        return Map.of(
                "items", items,
                "page", resultPage.getNumber(),
                "size", resultPage.getSize(),
                "totalElements", resultPage.getTotalElements(),
                "totalPages", resultPage.getTotalPages()
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<CallDetailDto> getCall(@PathVariable String id) {
        return callRepository.findById(id)
                .map(c -> {
                    List<ViolationEntity> vs = violationRepository.findByCallIdOrderByRuleIdAscUtteranceIndexAsc(id);
                    List<Utterance> transcript = parseTranscript(c.getTranscript());
                    List<ViolationDto> vDtos = vs.stream()
                            .map(v -> new ViolationDto(v.getRuleId(), v.getSeverity(), v.getEvidence(),
                                    v.getUtteranceIndex(), v.getExplanation()))
                            .toList();
                    return ResponseEntity.ok(new CallDetailDto(
                            c.getCallId(),
                            c.getCustomerId(),
                            c.getTimezone(),
                            c.getStartedAt(),
                            c.getAuditedAt(),
                            c.getDuration(),
                            c.isCustomerOnDncList(),
                            c.getVerdict(),
                            c.getSemanticScore(),
                            transcript,
                            vDtos
                    ));
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private String validateCall(Call call) {
        if (call == null) {
            return "Call payload must not be null";
        }
        if (call.id() != null) {
            if (call.id().length() > MAX_ID_LENGTH) {
                return "Call id exceeds max length of " + MAX_ID_LENGTH;
            }
            if (hasNul(call.id())) {
                return "Call id contains invalid NUL byte";
            }
        }
        if (call.customerId() == null || call.customerId().isBlank() || call.customerId().length() > MAX_ID_LENGTH) {
            return "customerId is required and must be <= " + MAX_ID_LENGTH + " chars";
        }
        if (hasNul(call.customerId())) {
            return "customerId contains invalid NUL byte";
        }
        if (call.timezone() == null || call.timezone().isBlank() || call.timezone().length() > MAX_TZ_LENGTH || hasNul(call.timezone())) {
            return "Valid IANA timezone is required";
        }
        try {
            ZoneId.of(call.timezone());
        } catch (Exception ex) {
            return "Invalid timezone: " + call.timezone();
        }
        if (call.startedAtUtc() == null) {
            return "startedAtUtc is required";
        }
        if (call.utterances() == null) {
            return "utterances must not be null";
        }
        for (int i = 0; i < call.utterances().size(); i++) {
            Utterance u = call.utterances().get(i);
            if (u == null || u.speaker() == null) {
                return "utterance[" + i + "] and speaker must not be null";
            }
            if (hasNul(u.text())) {
                return "utterance[" + i + "].text contains invalid NUL byte";
            }
        }
        return null;
    }

    private static boolean hasNul(String s) {
        return s != null && s.indexOf('\0') >= 0;
    }

    private Call ensureCallId(Call call) {
        if (call.id() != null && !call.id().isBlank()) {
            return call;
        }
        return new Call(
                UUID.randomUUID().toString(),
                call.customerId(),
                call.timezone(),
                call.startedAtUtc(),
                call.durationSeconds(),
                call.customerOnDncList(),
                call.utterances()
        );
    }

    private List<Utterance> parseTranscript(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    public record CallSummaryDto(
            String callId, String customerId, String timezone,
            Instant startedAt, Instant auditedAt, int durationSeconds,
            Verdict verdict, List<String> rules, Severity maxSeverity, int violationCount) {
    }

    public record ViolationDto(
            String ruleId, Severity severity, String evidence, int utteranceIndex, String explanation) {
    }

    public record CallDetailDto(
            String callId, String customerId, String timezone,
            Instant startedAt, Instant auditedAt, int durationSeconds,
            boolean customerOnDncList, Verdict verdict, Double semanticScore,
            List<Utterance> utterances, List<ViolationDto> violations) {
    }
}
