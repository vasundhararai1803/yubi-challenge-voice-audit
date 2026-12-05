package com.voiceaudit.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceaudit.engine.AuditEngine;
import com.voiceaudit.policy.PolicyLoader;
import com.voiceaudit.rules.RuleRegistry;
import com.voiceaudit.rules.TestCalls;
import com.voiceaudit.semantic.NoOpSemanticChecker;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The offline file audit (used for out-of-sample evaluation) must classify the bundled samples
 * correctly, survive a malformed entry, and never emit a raw card number.
 */
class AuditFileRunnerTest {

    @Test
    @SuppressWarnings("unchecked")
    void auditsBundledSamplesAndSurvivesMalformedEntry() throws Exception {
        AuditEngine engine = new AuditEngine(new RuleRegistry(TestCalls.POLICY).getRules(), new NoOpSemanticChecker(), 0.65);
        AuditFileRunner runner = new AuditFileRunner(engine, new PolicyLoader("config/policy.yaml"),
                new ObjectMapper().findAndRegisterModules(), null);

        Map<String, Object> report = runner.auditFile(Path.of("samples/calls.json"));
        List<Map<String, Object>> results = (List<Map<String, Object>>) report.get("results");
        Map<String, String> verdicts = results.stream().collect(Collectors.toMap(
                r -> (String) r.get("callId"), r -> String.valueOf(r.get("verdict"))));

        assertThat(verdicts).containsEntry("sample-clean", "CLEAN")
                .containsEntry("sample-night-call", "VIOLATION")
                .containsEntry("sample-abuse-and-card", "VIOLATION")
                .containsEntry("sample-promise-no-disclosure", "VIOLATION")
                .containsEntry("sample-dnc-ignored", "VIOLATION")
                .containsEntry("sample-malformed", "NEEDS_REVIEW");
        assertThat(((Map<String, Object>) report.get("summary"))).containsEntry("total", 6);
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(report))
                .doesNotContain("4111 1111 1111 1111");
    }
}
