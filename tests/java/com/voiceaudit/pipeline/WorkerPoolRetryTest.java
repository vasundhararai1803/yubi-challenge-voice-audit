package com.voiceaudit.pipeline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceaudit.model.AuditResult;
import com.voiceaudit.model.Call;
import com.voiceaudit.policy.PolicyLoader;
import com.voiceaudit.rules.TestCalls;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every call a worker takes off the queue must end up either stored or dead-lettered, never dropped.
 */
class WorkerPoolRetryTest {

    @Test
    void transientFailureIsRetriedUntilTheBatchSucceeds() throws InterruptedException {
        FlakyAuditService service = new FlakyAuditService(2, null);
        runCalls(service, 20, 5);

        assertThat(service.saved).hasSize(20);
        assertThat(service.deadLettered).isEmpty();
    }

    @Test
    void persistentFailureIsolatesCallsAndDeadLettersOnlyTheBadOne() throws InterruptedException {
        FlakyAuditService service = new FlakyAuditService(Integer.MAX_VALUE, "call-7");
        runCalls(service, 20, 3);

        assertThat(service.deadLettered).containsExactly("call-7");
        assertThat(service.saved).hasSize(19).doesNotContain("call-7");
    }

    private static void runCalls(FlakyAuditService service, int count, int maxAttempts) throws InterruptedException {
        InMemoryCallQueue queue = new InMemoryCallQueue(100);
        for (int i = 0; i < count; i++) {
            queue.enqueue(new Call("call-" + i, "c", "UTC", TestCalls.DAYTIME_KOLKATA_UTC, 30, false, List.of()));
        }
        WorkerPool pool = new WorkerPool(queue, service, 2, maxAttempts, 1);
        pool.start();
        try {
            assertThat(pool.awaitIdle(Duration.ofSeconds(10))).isTrue();
        } finally {
            pool.shutdownAndDrain();
        }
    }

    /** Batch writes fail {@code batchFailures} times; {@code poisonId} (if set) can never be stored. */
    private static final class FlakyAuditService extends AuditService {
        final Set<String> saved = ConcurrentHashMap.newKeySet();
        final Set<String> deadLettered = ConcurrentHashMap.newKeySet();
        private final AtomicInteger batchFailuresLeft;
        private final String poisonId;

        FlakyAuditService(int batchFailures, String poisonId) {
            super(null, new PolicyLoader("config/policy.yaml"), null, null, null, null, null,
                    new ObjectMapper(), "target/test-dlq.jsonl");
            this.batchFailuresLeft = new AtomicInteger(batchFailures);
            this.poisonId = poisonId;
        }

        @Override
        public List<AuditResult> processBatch(List<Call> calls) {
            if (batchFailuresLeft.getAndDecrement() > 0) {
                throw new IllegalStateException("database unavailable");
            }
            calls.forEach(this::process);
            return List.of();
        }

        @Override
        public AuditResult process(Call call) {
            if (call.id().equals(poisonId)) {
                throw new IllegalStateException("bad record");
            }
            saved.add(call.id());
            return null;
        }

        @Override
        public void sendToDeadLetter(Call call, Exception cause) {
            deadLettered.add(call.id());
        }
    }
}
