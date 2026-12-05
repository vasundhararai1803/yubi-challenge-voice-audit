package com.voiceaudit.pipeline;

import com.voiceaudit.benchmark.BenchmarkRunner;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.rules.TestCalls;
import com.voiceaudit.store.CallRepository;
import com.voiceaudit.store.DeadLetterRepository;
import com.voiceaudit.store.ViolationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression tests for the must-fix review findings: auth, PII at rest, silent loss, benchmark wipe.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SafetyFixesTest {

    private static final String KEY = "test-secret-key";
    private static final String CARD = "4111 1111 1111 1111";

    @Autowired private MockMvc mvc;
    @Autowired private AuditService auditService;
    @Autowired private WorkerPool workerPool;
    @Autowired private BenchmarkRunner benchmarkRunner;
    @Autowired private CallRepository callRepository;
    @Autowired private ViolationRepository violationRepository;
    @Autowired private DeadLetterRepository deadLetterRepository;

    @BeforeEach
    void reset() throws InterruptedException {
        workerPool.awaitIdle(Duration.ofSeconds(10));
        violationRepository.deleteAll();
        callRepository.deleteAll();
        deadLetterRepository.deleteAll();
    }

    @Test
    void apiRequiresKeyButHealthAndDashboardArePublic() throws Exception {
        mvc.perform(get("/api/stats/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats/summary").header("X-API-Key", "wrong")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/demo/generate")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/stats/summary").header("X-API-Key", KEY)).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/index.html")).andExpect(status().isOk());
    }

    @Test
    void storedTranscriptAndEvidenceNeverContainRawCardNumber() {
        Call call = new Call("pii-1", "c1", "Asia/Kolkata", TestCalls.DAYTIME_KOLKATA_UTC, 60, false, List.of(
                new Utterance(0, Speaker.AGENT, 2, "This call is being recorded."),
                new Utterance(1, Speaker.CUSTOMER, 8, "My card is " + CARD + "."),
                new Utterance(2, Speaker.AGENT, 12, "I'll waive your loan, card " + CARD + " noted.")));
        auditService.process(call);

        assertThat(callRepository.findById("pii-1").orElseThrow().getTranscript())
                .doesNotContain(CARD).contains("CARD ****1111");
        assertThat(violationRepository.findByCallIdOrderByRuleIdAscUtteranceIndexAsc("pii-1"))
                .isNotEmpty()
                .allSatisfy(v -> assertThat(v.getEvidence()).doesNotContain(CARD));
    }

    @Test
    void nulBytesAreStrippedInsteadOfLosingTheCall() {
        Call call = new Call("nul-1", "c1", "UTC", TestCalls.DAYTIME_KOLKATA_UTC, 60, false,
                List.of(new Utterance(0, Speaker.AGENT, 2, "hi\u0000 there")));
        auditService.processBatch(List.of(call, sample("nul-2")));

        assertThat(callRepository.existsById("nul-1")).isTrue();
        assertThat(callRepository.existsById("nul-2")).isTrue();
    }

    @Test
    void deadLetterKeepsTheCallWithMaskedPayload() {
        Call call = new Call("dlq-1", "c1", "UTC", TestCalls.DAYTIME_KOLKATA_UTC, 60, false,
                List.of(new Utterance(0, Speaker.AGENT, 2, "card " + CARD)));
        auditService.sendToDeadLetter(call, new RuntimeException("boom"));

        assertThat(deadLetterRepository.findAll()).singleElement().satisfies(d -> {
            assertThat(d.getCallId()).isEqualTo("dlq-1");
            assertThat(d.getErrorMessage()).isEqualTo("boom");
            assertThat(d.getPayload()).doesNotContain(CARD);
        });
    }

    @Test
    void benchmarkRefusesPublicSchemaAndNeverDeletesOtherCalls() throws Exception {
        assertThatThrownBy(() -> benchmarkRunner.run(new DefaultApplicationArguments("--benchmark")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("public");

        auditService.process(sample("real-customer-call"));
        benchmarkRunner.executeBenchmark(50, 7);

        assertThat(callRepository.existsById("real-customer-call")).isTrue();
        assertThat(callRepository.count()).isEqualTo(51);
    }

    private static Call sample(String id) {
        return new Call(id, "c", "Asia/Kolkata", TestCalls.DAYTIME_KOLKATA_UTC, 30, false,
                List.of(new Utterance(0, Speaker.AGENT, 2, "This call is being recorded.")));
    }
}
