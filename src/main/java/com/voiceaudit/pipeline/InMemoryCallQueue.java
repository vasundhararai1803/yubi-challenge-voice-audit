package com.voiceaudit.pipeline;

import com.voiceaudit.model.Call;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Bounded in-memory {@link CallQueue} backed by {@link ArrayBlockingQueue},
 * applying blocking backpressure to producers when full.
 */
@Component
public class InMemoryCallQueue implements CallQueue {

    private final BlockingQueue<Call> queue;
    private final int capacity;

    public InMemoryCallQueue(@Value("${audit.queue-capacity:10000}") int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Queue capacity must be positive");
        }
        this.capacity = capacity;
        this.queue = new ArrayBlockingQueue<>(capacity);
    }

    @Override
    public void enqueue(Call call) throws InterruptedException {
        queue.put(call);
    }

    @Override
    public boolean offer(Call call, long timeoutMs) throws InterruptedException {
        return queue.offer(call, timeoutMs, TimeUnit.MILLISECONDS);
    }

    @Override
    public Call poll(long timeoutMs) throws InterruptedException {
        return queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
    }

    @Override
    public int drainTo(Collection<Call> target, int maxElements) {
        return queue.drainTo(target, maxElements);
    }

    @Override
    public int size() {
        return queue.size();
    }

    @Override
    public int capacity() {
        return capacity;
    }
}
