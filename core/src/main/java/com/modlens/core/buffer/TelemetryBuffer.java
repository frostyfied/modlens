package com.modlens.core.buffer;

import com.modlens.core.model.MetricSample;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A high-throughput, thread-safe, bounded memory buffer for metric samples.
 * <p>
 * Insertion is strictly non-blocking. If the buffer is full, the oldest samples
 * are discarded to prevent unbounded memory growth and protect the Minecraft main loop.
 */
public class TelemetryBuffer {

    private final int capacity;
    private final ConcurrentLinkedDeque<MetricSample> deque;
    private final AtomicInteger size;
    private final AtomicLong droppedCount;

    public TelemetryBuffer(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be positive, got: " + capacity);
        }
        this.capacity = capacity;
        this.deque = new ConcurrentLinkedDeque<>();
        this.size = new AtomicInteger(0);
        this.droppedCount = new AtomicLong(0);
    }

    /**
     * Offers a metric sample to the buffer.
     * Never blocks. Discards oldest sample if buffer is at capacity.
     *
     * @param sample the metric sample to store
     */
    public void offer(MetricSample sample) {
        Objects.requireNonNull(sample, "Sample cannot be null");

        while (size.get() >= capacity) {
            MetricSample removed = deque.pollFirst();
            if (removed != null) {
                size.decrementAndGet();
                droppedCount.incrementAndGet();
            } else {
                break;
            }
        }

        deque.offerLast(sample);
        size.incrementAndGet();
    }

    /**
     * Drains all currently queued samples into an unmodifiable list.
     *
     * @return drained list of samples
     */
    public List<MetricSample> drainAll() {
        return drain(Integer.MAX_VALUE);
    }

    /**
     * Drains up to {@code maxElements} from the queue.
     *
     * @param maxElements maximum elements to retrieve
     * @return drained list of samples
     */
    public List<MetricSample> drain(int maxElements) {
        if (maxElements <= 0) return List.of();

        List<MetricSample> drained = new ArrayList<>(Math.min(size.get(), maxElements));
        MetricSample sample;
        while (drained.size() < maxElements && (sample = deque.pollFirst()) != null) {
            size.decrementAndGet();
            drained.add(sample);
        }
        return drained;
    }

    public int size() {
        return Math.max(0, size.get());
    }

    public int capacity() {
        return capacity;
    }

    public long droppedCount() {
        return droppedCount.get();
    }

    public boolean isEmpty() {
        return deque.isEmpty();
    }
}
