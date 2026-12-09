package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.InboxId;
import de.augmentia.oc.engine.core.model.Location;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.StoredEvent;
import de.augmentia.oc.engine.core.model.EventDraft;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.SessionEvent.Builder;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class QocEventCodecTest {

    private final QocEventCodec codec = QocEventCodec.standard();

    @Test
    void roundTripsASimpleEvent() {
        SessionId session = SessionId.create();
        SessionEvent original = new SessionEvent.ExecutionStarted(session);

        StoredEvent stored = decode(encode(original, session));

        assertThat(stored.aggregateId()).isEqualTo(session.value());
        assertThat(stored.seq().value()).isEqualTo(1);
        assertThat(stored.type()).isEqualTo("ExecutionStarted");
        assertThat(stored.version()).isEqualTo(1);
        assertThat(stored.payload()).isEqualTo(original);
    }

    @Test
    void roundTripsNestedOptionAndCollections() {
        SessionId session = SessionId.create();
        SessionEvent original = new SessionEvent.SessionCreated(session,
                new Location(Path.of("/work"), ProjectId.create(), Option.none()),
                AgentId.create(), Option.none(), Instant.parse("2026-12-09T10:00:00Z"));

        StoredEvent stored = decode(encode(original, session));

        assertThat(stored.payload()).isEqualTo(original);
    }

    @Test
    void roundTripsWorkflowEvents() {
        SessionId session = SessionId.create();
        SessionEvent original = new SessionEvent.WorkflowRunStarted(session, "run-1", "wf-1",
                "v1", "hash", "input", "owner", Instant.EPOCH, "name", "parent", "agent-hash", "node-1");

        StoredEvent stored = decode(encode(original, session));

        assertThat(stored.payload()).isEqualTo(original);
    }

    @Test
    void keepsTheQocSequenceIndependentOfSpringMessageEvents() {
        SessionId session = SessionId.create();
        Builder message = org.springframework.ai.session.SessionEvent.builder()
                .sessionId(session.value())
                .type(org.springframework.ai.session.EventType.MESSAGE)
                .message(new org.springframework.ai.chat.messages.UserMessage("hello"));

        assertThat(codec.decode(session.value(), 1, message.build())).isEmpty();
    }

    @Test
    void skipsEventsWithoutTheEnvelope() {
        var event = org.springframework.ai.session.SessionEvent.builder()
                .sessionId("s-1")
                .type(org.springframework.ai.session.EventType.of("QOC.CUSTOM"))
                .payload("type", "Custom")
                .build();

        assertThat(codec.decode("s-1", 1, event)).isEmpty();
    }

    @Test
    void skipsMalformedPayloadData() {
        var event = org.springframework.ai.session.SessionEvent.builder()
                .sessionId("s-1")
                .type(org.springframework.ai.session.EventType.of("QOC.EXECUTION_STARTED"))
                .payload("type", "ExecutionStarted")
                .payload("version", 1)
                .payload("data", "{not json")
                .build();

        Optional<StoredEvent> decoded = codec.decode("s-1", 1, event);

        assertThat(decoded).isEmpty();
    }

    private org.springframework.ai.session.SessionEvent encode(SessionEvent payload, SessionId session) {
        return codec.encode(new EventDraft(session.value(), 1, payload));
    }

    private StoredEvent decode(org.springframework.ai.session.SessionEvent event) {
        return codec.decode(event.getSessionId(), 1, event).orElseThrow();
    }
}
