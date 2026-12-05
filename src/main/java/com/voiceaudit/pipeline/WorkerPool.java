package com.voiceaudit.pipeline;

import com.voiceaudit.model.Call;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

/**
 * Multi-threaded worker pool consuming {@link CallQueue}, retrying transient failures
 * with exponential backoff, routing exhausted calls to DLQ, and draining cleanly on shutdown.
 */
@Component
public class WorkerPool {

    private static final Logger log = LoggerFactory.getLogger(WorkerPool.class);
    private static final int MAX_BATCH_SIZE = 100;
    private static final long MAX_BACKOFF_MS = 5_000;

    private final CallQueue callQueue;
    private final AuditService auditService;
    private final int workerCount;
    private final int maxRetryAttempts;
    private final long baseBackoffMs;
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Object takeLock = new Object();
    private final AtomicInteger busyWorkers = new AtomicInteger(0);
    private final AtomicLong processedCount = new AtomicLong(0);
    private volatile BiConsumer<Call, Long> completionListener;

    public WorkerPool(
            CallQueue callQueue,
            AuditService auditService,
            @Value("${audit.workers:0}") int configuredWorkers,
            @Value("${audit.retry.max-attempts:10}") int maxRetryAttempts,
            @Value("${audit.retry.backoff-ms:200}") long baseBackoffMs) {
        this.callQueue = callQueue;
        this.auditService = auditService;
        this.workerCount = configuredWorkers > 0
                ? configuredWorkers
                : Math.max(2, Runtime.getRuntime().availableProcessors());
        this.maxRetryAttempts = Math.max(1, maxRetryAttempts);
        this.baseBackoffMs = Math.max(1, baseBackoffMs);
    }

    @PostConstruct
    public synchronized void start() {
        if (running.getAndSet(true)) {
            return;
        }
        accepting.set(true);
        for (int i = 0; i < workerCount; i++) {
            Thread worker = new Thread(this::runLoop, "audit-worker-" + i);
            worker.setDaemon(true);
            threads.add(worker);
            worker.start();
        }
        log.info("Started WorkerPool with {} worker threads", workerCount);
    }

    private void runLoop() {
        List<Call> batch = new ArrayList<>(MAX_BATCH_SIZE);
        while (running.get() || callQueue.size() > 0) {
            try {
                batch.clear();
                synchronized (takeLock) {
                    Call first = callQueue.poll(0);
                    if (first != null) {
                        busyWorkers.incrementAndGet();
                        batch.add(first);
                        callQueue.drainTo(batch, MAX_BATCH_SIZE - 1);
                    }
                }
                if (batch.isEmpty()) {
                    if (!accepting.get() && callQueue.size() == 0) {
                        break;
                    }
                    Thread.sleep(10);
                    continue;
                }
                try {
                    processWithRetry(batch);
                } finally {
                    busyWorkers.decrementAndGet();
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void processWithRetry(List<Call> batch) throws InterruptedException {
        long startNs = System.nanoTime();
        Exception lastError = null;
        for (int attempt = 0; attempt < maxRetryAttempts; attempt++) {
            try {
                auditService.processBatch(batch);
                recordCompletion(batch, System.nanoTime() - startNs);
                return;
            } catch (Exception ex) {
                lastError = ex;
                if (attempt + 1 >= maxRetryAttempts) {
                    break;
                }
                long sleepMs = Math.min(MAX_BACKOFF_MS, baseBackoffMs * (1L << Math.min(attempt, 10)));
                log.warn("Batch of {} failed (attempt {}/{}), retrying in {}ms: {}",
                        batch.size(), attempt + 1, maxRetryAttempts, sleepMs, ex.getMessage());
                Thread.sleep(sleepMs);
            }
        }

        // The whole batch already had its retry budget. Try each call once so a single bad
        // record cannot sink the rest, and dead-letter whatever still fails: never drop a call.
        log.error("Batch of {} failed after {} attempts; isolating calls", batch.size(), maxRetryAttempts, lastError);
        for (Call call : batch) {
            try {
                auditService.process(call);
            } catch (Exception ex) {
                auditService.sendToDeadLetter(call, ex);
            }
        }
        recordCompletion(batch, System.nanoTime() - startNs);
    }

    private void recordCompletion(List<Call> batch, long elapsedNs) {
        processedCount.addAndGet(batch.size());
        BiConsumer<Call, Long> listener = this.completionListener;
        if (listener != null && !batch.isEmpty()) {
            long perCallNs = elapsedNs / batch.size();
            for (Call c : batch) {
                listener.accept(c, perCallNs);
            }
        }
    }

    public boolean awaitIdle(Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            synchronized (takeLock) {
                if (callQueue.size() == 0 && busyWorkers.get() == 0) {
                    return true;
                }
            }
            Thread.sleep(10);
        }
        synchronized (takeLock) {
            return callQueue.size() == 0 && busyWorkers.get() == 0;
        }
    }

    @PreDestroy
    public void shutdownAndDrain() {
        accepting.set(false);
        try {
            awaitIdle(Duration.ofSeconds(15));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        running.set(false);
        for (Thread t : threads) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        threads.clear();
    }

    public void setCompletionListener(BiConsumer<Call, Long> listener) {
        this.completionListener = listener;
    }

    public int getWorkerCount() {
        return workerCount;
    }

    public long getProcessedCount() {
        return processedCount.get();
    }
}
