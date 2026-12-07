package de.augmentia.oc.engine.http;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded hand-off between the synchronous event publisher and one SSE
 * subscriber. A slow client loses the oldest queued events instead of blocking
 * the publisher; {@link #dropped()} exposes the loss for observability.
 */
public final class SseLiveBuffer {

    private final BlockingQueue<String> queue;
    private final AtomicLong dropped = new AtomicLong();

    public SseLiveBuffer(int capacity) {
        this.queue = new ArrayBlockingQueue<>(Math.max(1, capacity));
    }

    /** Enqueues an event, dropping the oldest one when the buffer is full. */
    public void offer(String json) {
        if (json == null) return;
        if (queue.offer(json)) return;
        if (queue.poll() != null) dropped.incrementAndGet();
        if (!queue.offer(json)) dropped.incrementAndGet();
    }

    /** Waits for the next event, or returns {@code null} on timeout. */
    public String poll(long timeout, TimeUnit unit) throws InterruptedException {
        return queue.poll(timeout, unit);
    }

    public long dropped() {
        return dropped.get();
    }

    public int size() {
        return queue.size();
    }
}
