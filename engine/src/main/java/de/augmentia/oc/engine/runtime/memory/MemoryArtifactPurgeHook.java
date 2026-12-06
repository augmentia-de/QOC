package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.ArtifactRef;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.MemoryPurgeContext;
import de.augmentia.oc.engine.core.port.runtime.MemoryPurgeHook;
import de.augmentia.oc.engine.core.port.store.ProvenanceStore;
import de.augmentia.oc.engine.core.port.store.ToolOutputStore;
import de.augmentia.oc.engine.core.port.store.ToolResultCache;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Built-in purge hook for host-owned artifacts that can be associated with a
 * memory fact through its provenance entries.
 *
 * <p>Recognized provenance forms are {@code session:<id>} and
 * {@code artifact://<session>/<artifact>}. The hook is deliberately
 * conservative: facts without a resolvable session id are ignored.</p>
 */
public final class MemoryArtifactPurgeHook implements MemoryPurgeHook {

    private final ToolResultCache toolResults;
    private final ToolOutputStore toolOutputs;
    private final ProvenanceStore provenance;

    public MemoryArtifactPurgeHook(ToolResultCache toolResults, ToolOutputStore toolOutputs,
                                   ProvenanceStore provenance) {
        this.toolResults = toolResults;
        this.toolOutputs = toolOutputs;
        this.provenance = provenance;
    }

    @Override
    public void purge(MemoryPurgeContext context) {
        if (context == null) return;
        for (SessionId session : sessions(context.facts())) {
            if (toolResults != null) toolResults.deleteBySession(session.value());
            if (toolOutputs != null) toolOutputs.deleteBySession(session);
            if (provenance != null) provenance.deleteBySession(session);
        }
    }

    @Override
    public void purge(de.augmentia.oc.engine.core.model.MemoryScope scope) {
        // Without captured facts there is no session to resolve; host hooks
        // that need more can override the context-aware method.
    }

    /** Extracts unique valid sessions from fact provenance entries. */
    public static Set<SessionId> sessions(List<Fact> facts) {
        Set<SessionId> sessions = new LinkedHashSet<>();
        if (facts == null) return sessions;
        for (Fact fact : facts) {
            if (fact == null) continue;
            for (String source : fact.provenance()) {
                SessionId session = session(source);
                if (session != null) sessions.add(session);
            }
        }
        return sessions;
    }

    private static SessionId session(String source) {
        if (source == null || source.isBlank()) return null;
        String value = source.trim();
        try {
            if (value.startsWith(ArtifactRef.SCHEME)) {
                return ArtifactRef.parse(value).session();
            }
            if (value.startsWith("session:")) {
                return SessionId.parse(value.substring("session:".length()));
            }
            if (value.startsWith("session=")) {
                return SessionId.parse(value.substring("session=".length()));
            }
        } catch (IllegalArgumentException ignored) {
            // A provenance entry is not required to be a session reference.
        }
        return null;
    }
}
