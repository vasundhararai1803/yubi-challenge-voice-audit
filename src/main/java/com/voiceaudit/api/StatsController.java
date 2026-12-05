package com.voiceaudit.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.store.CallRepository;
import com.voiceaudit.store.ViolationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * REST endpoints for audit summary statistics, rule/severity breakdowns, and latest benchmark metrics.
 */
@RestController
@RequestMapping("/api")
public class StatsController {

    private final CallRepository callRepository;
    private final ViolationRepository violationRepository;
    private final ObjectMapper objectMapper;
    private final Path metricsPath;

    public StatsController(
            CallRepository callRepository,
            ViolationRepository violationRepository,
            ObjectMapper objectMapper,
            @Value("${audit.metrics-file:target/latest-metrics.json}") String metricsFile) {
        this.callRepository = callRepository;
        this.violationRepository = violationRepository;
        this.objectMapper = objectMapper;
        this.metricsPath = Path.of(metricsFile);
    }

    @GetMapping("/stats/summary")
    public Map<String, Object> summary() {
        long total = callRepository.count();
        long clean = callRepository.countByVerdict(Verdict.CLEAN);
        long violations = callRepository.countByVerdict(Verdict.VIOLATION);
        long needsReview = callRepository.countByVerdict(Verdict.NEEDS_REVIEW);
        double violationRate = total == 0 ? 0.0 : (double) violations / total;
        return Map.of(
                "totalCalls", total,
                "cleanCount", clean,
                "violationCount", violations,
                "needsReviewCount", needsReview,
                "violationRate", violationRate
        );
    }

    @GetMapping("/stats/rules")
    public List<Map<String, Object>> rulesRanked() {
        return violationRepository.countByRuleRanked().stream()
                .map(row -> Map.<String, Object>of(
                        "ruleId", row[0].toString(),
                        "count", ((Number) row[1]).longValue()
                ))
                .toList();
    }

    @GetMapping("/stats/severity")
    public List<Map<String, Object>> severityBreakdown() {
        return violationRepository.countBySeverity().stream()
                .map(row -> Map.<String, Object>of(
                        "severity", row[0].toString(),
                        "count", ((Number) row[1]).longValue()
                ))
                .toList();
    }

    @GetMapping("/metrics/latest")
    public ResponseEntity<Object> latestMetrics() {
        try {
            if (!Files.exists(metricsPath)) {
                return ResponseEntity.ok(Map.of("available", false));
            }
            Object json = objectMapper.readValue(metricsPath.toFile(), Object.class);
            return ResponseEntity.ok(json);
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("available", false, "error", e.getMessage()));
        }
    }
}
