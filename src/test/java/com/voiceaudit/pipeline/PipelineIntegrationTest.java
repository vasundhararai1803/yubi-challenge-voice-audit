package com.voiceaudit.pipeline;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.store.CallRepository;
import com.voiceaudit.store.ViolationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class PipelineIntegrationTest {

    @Autowired
    private CallQueue callQueue;

    @Autowired
    private WorkerPool workerPool;

    @Autowired
    private AuditService auditService;

    @Autowired
    private CallRepository callRepository;

    @Autowired
    private ViolationRepository violationRepository;

    @BeforeEach
    void cleanDb() throws InterruptedException {
        workerPool.awaitIdle(Duration.ofSeconds(10));
        violationRepository.deleteAll();
        callRepository.deleteAll();
    }

    @Test
    void duplicateDeliveryYieldsExactlyOneStoredResult() {
        Call call = sampleCall("dup-call-1", true);
        auditService.process(call);
        auditService.process(call);
        auditService.processBatch(List.of(call, call));

        assertThat(callRepository.count()).isEqualTo(1);
        assertThat(violationRepository.findByCallIdOrderByRuleIdAscUtteranceIndexAsc("dup-call-1")).hasSize(1);
    }

    @Test
    void concurrentWorkersProcess10kCallsWithZeroLossAndZeroDuplicates() throws InterruptedException {
        int total = 10_000;
        for (int i = 0; i < total; i++) {
            callQueue.enqueue(sampleCall("batch-call-" + i, i % 5 == 0));
        }
        assertThat(workerPool.awaitIdle(Duration.ofSeconds(30))).isTrue();

        assertThat(callRepository.count()).isEqualTo(total);
        assertThat(violationRepository.count()).isEqualTo(total / 5);
    }

    @Test
    void simulatedWorkerCrashAndRedeliveryIsSafe() {
        Call valid = sampleCall("crash-call-1", false);
        Call offending = sampleCall("crash-call-2", true);

        // First partial delivery succeeded for crash-call-1, crashed before crash-call-2, then both redelivered
        auditService.process(valid);
        auditService.processBatch(List.of(valid, offending));

        assertThat(callRepository.count()).isEqualTo(2);
        assertThat(violationRepository.count()).isEqualTo(1);
    }

    @Test
    void boundedQueueAppliesBackpressureWhenFull() throws InterruptedException {
        InMemoryCallQueue smallQueue = new InMemoryCallQueue(2);
        smallQueue.enqueue(sampleCall("q-1", false));
        smallQueue.enqueue(sampleCall("q-2", false));

        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        Thread producer = new Thread(() -> {
            try {
                blocked.countDown();
                smallQueue.enqueue(sampleCall("q-3", false));
                completed.countDown();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        producer.start();

        assertThat(blocked.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(completed.await(150, TimeUnit.MILLISECONDS)).isFalse();

        // Drain one item -> producer unblocks
        assertThat(smallQueue.poll(500)).isNotNull();
        assertThat(completed.await(2, TimeUnit.SECONDS)).isTrue();
        producer.join(1000);
    }

    private Call sampleCall(String id, boolean dnc) {
        List<Utterance> utterances = new ArrayList<>();
        utterances.add(new Utterance(0, Speaker.AGENT, 4, "Hello, this call is being recorded."));
        utterances.add(new Utterance(1, Speaker.CUSTOMER, 10, "Okay, thank you."));
        return new Call(
                id,
                "cust-" + id,
                "Asia/Kolkata",
                Instant.parse("2026-06-15T05:00:00Z"),
                60,
                dnc,
                utterances
        );
    }
}
