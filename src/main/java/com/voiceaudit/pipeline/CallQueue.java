package com.voiceaudit.pipeline;

import com.voiceaudit.model.Call;

import java.util.Collection;

/**
 * Bounded queue abstraction decoupling call ingestion from worker audit execution.
 * A Kafka-backed adapter can implement this interface for distributed deployments.
 */
public interface CallQueue {

    void enqueue(Call call) throws InterruptedException;

    boolean offer(Call call, long timeoutMs) throws InterruptedException;

    Call poll(long timeoutMs) throws InterruptedException;

    int drainTo(Collection<Call> target, int maxElements);

    int size();

    int capacity();
}
