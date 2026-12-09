package de.augmentia.oc.engine.adapter.langchain4j.provider;

import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.model.Option;

import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Producer/consumer bridge between the asynchronous LangChain4j callbacks
 * (producer) and the synchronous QOC stream consumer.
 *
 * <p>Replaces the former {@code CountDownLatch} buffering: the consumer pulls
 * events as they arrive instead of waiting for the whole response. A bounded
 * inactivity timeout turns a provider that never calls back into a
 * {@link FailureKind.Timeout} event; an interrupt is reported the same way and
 * the interrupt flag is restored. The queue is unbounded on purpose: the
 * producer must never block on a consumer that stopped early.</p>
 */
final class EventStream {

    private static final Duration DEFAULT_INACTIVITY_TIMEOUT = Duration.ofMinutes(2);
    private static final String TIMEOUT_PROPERTY = "qoc.langchain4j.stream-timeout-seconds";

    private final BlockingQueue<Option<ModelEvent>> queue = new LinkedBlockingQueue<>();
    private final List<ModelEvent> emitted = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Duration inactivityTimeout;
    private volatile boolean terminated;

    EventStream() {
        this(configuredTimeout());
    }

    EventStream(Duration inactivityTimeout) {
        this.inactivityTimeout = inactivityTimeout == null ? DEFAULT_INACTIVITY_TIMEOUT : inactivityTimeout;
    }

    /** Called from the LC callback thread. Never blocks. */
    void emit(ModelEvent event) {
        if (event != null && !terminated) {
            emitted.add(event);
            queue.offer(Option.some(event));
        }
    }

    /** Events emitted so far, in order (for the optional LLM trace). */
    List<ModelEvent> emitted() {
        return List.copyOf(emitted);
    }

    /** Terminal signal; later emissions are dropped. */
    void terminate() {
        if (!terminated) {
            terminated = true;
            queue.offer(Option.none());
        }
    }

    /** Stops the producer when the consumer closes the stream early. */
    void cancel() {
        terminated = true;
        queue.clear();
        queue.offer(Option.none());
    }

    boolean isTerminated() {
        return terminated;
    }

    Stream<ModelEvent> stream() {
        Iterator<ModelEvent> iterator = new Iterator<>() {
            private ModelEvent next;
            private boolean done;

            @Override
            public boolean hasNext() {
                advance();
                return next != null;
            }

            @Override
            public ModelEvent next() {
                advance();
                if (next == null) throw new NoSuchElementException();
                ModelEvent event = next;
                next = null;
                return event;
            }

            private void advance() {
                if (next != null || done) return;
                Option<ModelEvent> item;
                try {
                    item = queue.poll(inactivityTimeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    terminated = true;
                    next = new ModelEvent.ProviderFailed(new FailureKind.Timeout(),
                            "interrupted while waiting for provider", Option.none(), Option.none());
                    done = true;
                    return;
                }
                if (item == null) {
                    terminated = true;
                    next = new ModelEvent.ProviderFailed(new FailureKind.Timeout(),
                            "provider stream inactivity timeout after " + inactivityTimeout,
                            Option.none(), Option.none());
                    done = true;
                    return;
                }
                if (item instanceof Option.Some<ModelEvent> some) {
                    next = some.value();
                } else {
                    done = true;
                }
            }
        };
        return StreamSupport.stream(
                        Spliterators.spliteratorUnknownSize(iterator,
                                Spliterator.ORDERED | Spliterator.NONNULL), false)
                .onClose(this::cancel);
    }

    private static Duration configuredTimeout() {
        String raw = System.getProperty(TIMEOUT_PROPERTY);
        if (raw == null || raw.isBlank()) raw = System.getenv("QOC_LC_STREAM_TIMEOUT_SECONDS");
        if (raw == null || raw.isBlank()) return DEFAULT_INACTIVITY_TIMEOUT;
        try {
            long seconds = Long.parseLong(raw.trim());
            return seconds <= 0 ? DEFAULT_INACTIVITY_TIMEOUT : Duration.ofSeconds(seconds);
        } catch (NumberFormatException e) {
            return DEFAULT_INACTIVITY_TIMEOUT;
        }
    }
}
