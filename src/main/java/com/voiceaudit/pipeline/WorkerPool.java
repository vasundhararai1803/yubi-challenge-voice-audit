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
 * Multi-threaded worker pool consuming {@link CallQueue} and invoking {@link AuditService},
 * supporting graceful drain on shutdown and optional per-call completion callbacks.
 */
@Component
public class WorkerPool {

    private static final Logger log = LoggerFactory.getLogger(WorkerPool.class);
    private static final int MAX_BATCH_SIZE = 100;

    private final CallQueue callQueue;
    private final AuditService auditService;
    private final int workerCount;
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger inFlight = new AtomicInteger(0);
    private final AtomicLong processedCount = new AtomicLong(0);
    private volatile BiConsumer<Call, Long> completionListener;

    public WorkerPool(
            CallQueue callQueue,
            AuditService auditService,
            @Value("${audit.workers:0}") int configuredWorkers) {
        this.callQueue = callQueue;
        this.auditService = auditService;
        this.workerCount = configuredWorkers > 0
                ? configuredWorkers
                : Math.max(2, Runtime.getRuntime().availableProcessors());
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
                Call first = callQueue.poll(50);
                if (first == null) {
                    if (!accepting.get() && callQueue.size() == 0) {
                        break;
                    }
                    continue;
                }
                batch.clear();
                batch.add(first);
                callQueue.drainTo(batch, MAX_BATCH_SIZE - 1);

                inFlight.addAndGet(batch.size());
                long startNs = System.nanoTime();
                try {
                    auditService.processBatch(batch);
                    long elapsedNs = System.nanoTime() - startNs;
                    processedCount.addAndGet(batch.size());
                    BiConsumer<Call, Long> listener = this.completionListener;
                    if (listener != null) {
                        long perCallNs = elapsedNs / batch.size();
                        for (Call c : batch) {
                            listener.accept(c, perCallNs);
                        }
                    }
                } catch (Exception ex) {
                    log.error("Worker failed processing batch of {} calls", batch.size(), ex);
                } finally {
                    inFlight.addAndGet(-batch.size());
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public boolean awaitIdle(Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (callQueue.size() == 0 && inFlight.get() == 0) {
                return true;
            }
            Thread.sleep(10);
        }
        return callQueue.size() == 0 && inFlight.get() == 0;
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
