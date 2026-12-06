package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.ArtifactRef;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProvenanceRecord;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.MemoryPurgeContext;
import de.augmentia.oc.engine.core.port.store.ProvenanceStore;
import de.augmentia.oc.engine.core.port.store.ToolOutputStore;
import de.augmentia.oc.engine.core.port.store.ToolResultCache;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.model.IdempotencyKey;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryArtifactPurgeHookTest {

    @Test
    void purgesSessionsReferencedByFactProvenance() {
        SessionId first = SessionId.create();
        SessionId second = SessionId.create();
        RecordingCache cache = new RecordingCache();
        RecordingOutputs outputs = new RecordingOutputs();
        RecordingProvenance provenance = new RecordingProvenance();
        MemoryArtifactPurgeHook hook = new MemoryArtifactPurgeHook(cache, outputs, provenance);
        List<Fact> facts = List.of(
                fact("session:" + first.value()),
                fact(ArtifactRef.SCHEME + second.value() + "/art_1"));

        hook.purge(new MemoryPurgeContext(MemoryScope.global(), facts));

        assertThat(cache.sessions).containsExactlyInAnyOrder(first, second);
        assertThat(outputs.sessions).containsExactlyInAnyOrder(first, second);
        assertThat(provenance.sessions).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void ignoresUnrelatedAndMalformedProvenance() {
        RecordingCache cache = new RecordingCache();
        RecordingOutputs outputs = new RecordingOutputs();
        RecordingProvenance provenance = new RecordingProvenance();
        MemoryArtifactPurgeHook hook = new MemoryArtifactPurgeHook(cache, outputs, provenance);

        hook.purge(new MemoryPurgeContext(MemoryScope.global(), List.of(
                fact("file:pom.xml"), fact("session:not-a-session"),
                fact("artifact://not-a-session/art_1"))));

        assertThat(cache.sessions).isEmpty();
        assertThat(outputs.sessions).isEmpty();
        assertThat(provenance.sessions).isEmpty();
    }

    @Test
    void toleratesMissingCollaborators() {
        MemoryArtifactPurgeHook hook = new MemoryArtifactPurgeHook(null, null, null);
        hook.purge(new MemoryPurgeContext(MemoryScope.global(),
                List.of(fact("session:" + SessionId.create().value()))));
    }

    private static Fact fact(String provenance) {
        return new Fact("f", "Quarkus", "version", "3.40", Instant.now(), Instant.now(),
                null, List.of(provenance), 1.0, 0, MemoryScope.global());
    }

    private static final class RecordingCache implements ToolResultCache {
        final Set<SessionId> sessions = new LinkedHashSet<>();

        @Override
        public Optional<JsonValue> find(IdempotencyKey key) {
            return Optional.empty();
        }

        @Override
        public void store(IdempotencyKey key, String sessionId, String toolName, JsonValue outcome) {
        }

        @Override
        public void delete(IdempotencyKey key) {
        }

        @Override
        public void deleteBySession(String sessionId) {
            sessions.add(SessionId.parse(sessionId));
        }

        @Override
        public int deleteCreatedBefore(Instant cutoff) {
            return 0;
        }
    }

    private static final class RecordingOutputs implements ToolOutputStore {
        final Set<SessionId> sessions = new LinkedHashSet<>();

        @Override
        public ArtifactRef save(SessionId session, String suffix, byte[] bytes) {
            return new ArtifactRef(session, suffix, "text/plain", "hash", 0);
        }

        @Override
        public Option<ArtifactRef> find(SessionId session, String id) {
            return Option.none();
        }

        @Override
        public byte[] load(SessionId session, String id) {
            return new byte[0];
        }

        @Override
        public void deleteBySession(SessionId session) {
            sessions.add(session);
        }

        @Override
        public void sweep(Instant olderThan) {
        }
    }

    private static final class RecordingProvenance implements ProvenanceStore {
        final Set<SessionId> sessions = new LinkedHashSet<>();

        @Override
        public void append(SessionId sessionId, ProvenanceRecord record) {
        }

        @Override
        public List<ProvenanceRecord> byMessage(SessionId sessionId, MessageId assistantMessageId) {
            return List.of();
        }

        @Override
        public List<ProvenanceRecord> bySession(SessionId sessionId, int limit) {
            return List.of();
        }

        @Override
        public void deleteBySession(SessionId sessionId) {
            sessions.add(sessionId);
        }
    }
}
