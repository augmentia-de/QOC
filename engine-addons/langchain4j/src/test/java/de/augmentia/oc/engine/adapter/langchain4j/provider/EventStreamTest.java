package de.augmentia.oc.engine.adapter.langchain4j.provider;

import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class EventStreamTest {

    @Test
    void inactivityTimeoutBecomesTimeoutEvent() {
        EventStream stream = new EventStream(Duration.ofMillis(50));

        List<ModelEvent> events = stream.stream().toList();

        assertThat(events).hasSize(1);
        assertThat(events.getFirst()).isInstanceOf(ModelEvent.ProviderFailed.class);
        assertThat(((ModelEvent.ProviderFailed) events.getFirst()).kind())
                .isInstanceOf(FailureKind.Timeout.class);
    }

    @Test
    void interruptIsReportedAsTimeoutAndKeepsTheFlag() throws Exception {
        EventStream stream = new EventStream(Duration.ofSeconds(30));
        AtomicReference<List<ModelEvent>> events = new AtomicReference<>();
        Thread consumer = Thread.ofVirtual().start(() -> events.set(stream.stream().toList()));
        Thread.sleep(100);
        consumer.interrupt();
        consumer.join(5_000);

        assertThat(events.get()).hasSize(1);
        assertThat(((ModelEvent.ProviderFailed) events.get().getFirst()).kind())
                .isInstanceOf(FailureKind.Timeout.class);
        assertThat(consumer.isInterrupted()).isTrue();
    }

    @Test
    void deliversEventsBeforeTerminationAndDropsLaterOnes() {
        EventStream stream = new EventStream(Duration.ofSeconds(5));
        stream.emit(new ModelEvent.TextDelta("b", "kept"));
        stream.terminate();
        stream.emit(new ModelEvent.TextDelta("b", "dropped"));

        List<ModelEvent> events = stream.stream().toList();

        assertThat(events).hasSize(1);
        assertThat(events.getFirst()).isEqualTo(new ModelEvent.TextDelta("b", "kept"));
    }

    @Test
    void cancelStopsTheProducer() {
        EventStream stream = new EventStream(Duration.ofSeconds(5));
        stream.cancel();

        assertThat(stream.isTerminated()).isTrue();
        assertThat(stream.stream().toList()).isEmpty();
    }
}
