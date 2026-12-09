package de.augmentia.oc.engine.adapter.memory;

import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ProvenanceRecord;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryProvenanceStoreTest {

    @Test
    void roundTrip() {
        InMemoryProvenanceStore store = new InMemoryProvenanceStore();
        SessionId sid = SessionId.create();
        MessageId mid = MessageId.create();
        ProvenanceRecord rec = new ProvenanceRecord(mid, List.of(), List.of(), List.of(),
                de.augmentia.oc.engine.core.model.Option.none(), "h", Instant.now());
        store.append(sid, rec);
        assertThat(store.byMessage(sid, mid)).hasSize(1);
        assertThat(store.bySession(sid, 10)).hasSize(1);
    }

    @Test
    void deleteBySessionIsScoped() {
        InMemoryProvenanceStore store = new InMemoryProvenanceStore();
        SessionId first = SessionId.create();
        SessionId second = SessionId.create();
        ProvenanceRecord record = new ProvenanceRecord(MessageId.create(), List.of(), List.of(),
                List.of(), de.augmentia.oc.engine.core.model.Option.none(), "h", Instant.now());
        store.append(first, record);
        store.append(second, record);

        store.deleteBySession(first);

        assertThat(store.bySession(first, 10)).isEmpty();
        assertThat(store.bySession(second, 10)).hasSize(1);
    }
}
