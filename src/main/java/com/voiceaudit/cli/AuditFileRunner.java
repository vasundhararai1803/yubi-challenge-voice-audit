package com.voiceaudit.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voiceaudit.engine.AuditEngine;
import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Verdict;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyLoader;
import com.voiceaudit.rules.impl.SensitiveDataLeakRule;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Audits a JSON file of calls offline and writes the verdicts to a JSON file:
 * {@code --audit-file=calls.json --audit-out=results.json}. Lets reviewers run the
 * auditor on their own (out-of-sample) data without the HTTP API or the database tables.
 *
 * <p>Input: a JSON array of calls (see {@code samples/calls.json}), or a single call object.
 * A malformed entry never aborts the run: it is reported as {@code NEEDS_REVIEW} with the
 * parse error. Evidence in the output is masked, like everything the service stores.
 */
@Component
public class AuditFileRunner implements ApplicationRunner {

    private final AuditEngine auditEngine;
    private final SensitiveDataLeakRule masker;
    private final ObjectMapper objectMapper;
    private final ApplicationContext context;

    public AuditFileRunner(AuditEngine auditEngine, PolicyLoader policyLoader,
                           ObjectMapper objectMapper, ApplicationContext context) {
        this.auditEngine = auditEngine;
        this.masker = new SensitiveDataLeakRule(policyLoader.getConfig().sensitiveData());
        this.objectMapper = objectMapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!args.containsOption("audit-file")) {
            return;
        }
        Path in = Path.of(args.getOptionValues("audit-file").get(0));
        Path out = Path.of(args.containsOption("audit-out")
                ? args.getOptionValues("audit-out").get(0)
                : "audit-results.json");

        Map<String, Object> report = auditFile(in);
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        objectMapper.writeValue(out.toFile(), report);
        System.out.println("\nAudited " + in + " -> " + out + "  summary=" + report.get("summary") + "\n");
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    public Map<String, Object> auditFile(Path in) throws Exception {
        JsonNode root = objectMapper.readTree(in.toFile());
        List<JsonNode> items = new ArrayList<>();
        if (root != null && root.isArray()) {
            root.forEach(items::add);
        } else if (root != null) {
            items.add(root);
        }

        // One fixed timestamp per run keeps the output reproducible for the same input.
        Instant auditedAt = Instant.now();
        Map<Verdict, Integer> counts = new EnumMap<>(Verdict.class);
        List<Map<String, Object>> results = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            JsonNode node = items.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            String fallbackId = node.hasNonNull("id") ? node.get("id").asText() : "item-" + i;
            try {
                Call call = objectMapper.treeToValue(node, Call.class);
                AuditResult r = auditEngine.audit(call, auditedAt);
                row.put("callId", call != null && call.id() != null ? call.id() : fallbackId);
                row.put("verdict", r.verdict());
                row.put("semanticScore", r.semanticScore());
                row.put("violations", r.violations().stream().map(this::maskedViolation).toList());
                counts.merge(r.verdict(), 1, Integer::sum);
            } catch (Exception ex) {
                row.put("callId", fallbackId);
                row.put("verdict", Verdict.NEEDS_REVIEW);
                row.put("error", "Malformed call: " + ex.getMessage());
                row.put("violations", List.of());
                counts.merge(Verdict.NEEDS_REVIEW, 1, Integer::sum);
            }
            results.add(row);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", items.size());
        for (Verdict v : Verdict.values()) {
            summary.put(v.name(), counts.getOrDefault(v, 0));
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("summary", summary);
        report.put("results", results);
        return report;
    }

    private Map<String, Object> maskedViolation(Violation v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ruleId", v.ruleId());
        m.put("severity", v.severity());
        m.put("utteranceIndex", v.utteranceIndex());
        m.put("evidence", masker.maskText(v.evidence()));
        m.put("explanation", v.explanation());
        return m;
    }
}
