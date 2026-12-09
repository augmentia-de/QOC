package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.StoredEvent;
import de.augmentia.oc.engine.core.port.store.Journal;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * QOC {@link Journal} on top of the Spring AI Session log.
 *
 * <p>The Spring log is the append-only truth; the QOC sequence is the position
 * of a QOC event among the QOC events of the session history (1-based). Events
 * of other types (for example Spring {@code MESSAGE} or {@code COMPACTION}
 * entries) do not consume a QOC sequence. Appends are compare-and-set on the
 * Spring event version and retried a bounded number of times, so concurrent
 * writers never produce duplicates or gaps.</p>
 *
 * <p>Limitations, deliberately documented:</p>
 * <ul>
 *   <li>a batch spanning several aggregates is not atomic across sessions
 *       (Spring CAS is per session); it is applied aggregate by aggregate in
 *       order,</li>
 *   <li>{@link #deleteOlderThan(Instant)} maps to Spring session expiry: a
 *       session is deleted when its TTL expired before the cutoff. Per-event
 *       retention keeps the legacy QOC table until cut-over.</li>
 * </ul>
 */
public final class QocSessionJournal implements Journal {

    /** Attempts before a permanently contended append fails. */
    public static final int MAX_CAS_RETRIES = 16;

    private final SessionService sessions;
    private final QocEventCodec codec;

    public QocSessionJournal(SessionService sessions, QocEventCodec codec) {
        if (sessions == null) throw new IllegalArgumentException("sessions must not be null");
        if (codec == null) throw new IllegalArgumentException("codec must not be null");
        this.sessions = sessions;
        this.codec = codec;
    }

    @Override
    public Seq append(EventDraft draft) {
        if (draft == null) throw new IllegalArgumentException("draft must not be null");
        return appendAll(List.of(draft)).getFirst();
    }

    @Override
    public List<Seq> appendAll(List<EventDraft> drafts) {
        if (drafts == null) throw new IllegalArgumentException("drafts must not be null");
        if (drafts.isEmpty()) return List.of();
        Map<String, List<EventDraft>> byAggregate = new LinkedHashMap<>();
        for (EventDraft draft : drafts) {
            if (draft == null) throw new IllegalArgumentException("drafts must not contain null");
            byAggregate.computeIfAbsent(draft.aggregateId(), id -> new ArrayList<>()).add(draft);
        }
        Map<String, List<Seq>> appended = new LinkedHashMap<>();
        for (Map.Entry<String, List<EventDraft>> entry : byAggregate.entrySet()) {
            appended.put(entry.getKey(), appendBatch(entry.getKey(), entry.getValue()));
        }
        List<Seq> result = new ArrayList<>(drafts.size());
        Map<String, Integer> cursor = new LinkedHashMap<>();
        for (EventDraft draft : drafts) {
            int index = cursor.merge(draft.aggregateId(), 1, Integer::sum) - 1;
            result.add(appended.get(draft.aggregateId()).get(index));
        }
        return List.copyOf(result);
    }

    private List<Seq> appendBatch(String aggregateId, List<EventDraft> drafts) {
        ensureSession(aggregateId);
        List<SessionEvent> events = drafts.stream().map(codec::encode).toList();
        for (int attempt = 0; attempt < MAX_CAS_RETRIES; attempt++) {
            // Read the version first: an append between the two reads changes the
            // version, so the CAS below fails and the position is re-read.
            long expectedVersion = sessions.getEventVersion(aggregateId);
            long position = lastSeq(aggregateId).value();
            if (sessions.appendEvents(aggregateId, events, expectedVersion)) {
                List<Seq> sequences = new ArrayList<>(drafts.size());
                for (int i = 1; i <= drafts.size(); i++) {
                    sequences.add(Seq.of(position + i));
                }
                return List.copyOf(sequences);
            }
        }
        throw new IllegalStateException(
                "CAS failed after " + MAX_CAS_RETRIES + " attempts for aggregate " + aggregateId);
    }

    private void ensureSession(String aggregateId) {
        sessions.findOrCreate(CreateSessionRequest.builder().id(aggregateId).build());
    }

    @Override
    public List<StoredEvent> history(String aggregateId, Seq after) {
        if (aggregateId == null || aggregateId.isBlank()) return List.of();
        long threshold = after == null ? 0 : after.value();
        List<StoredEvent> result = new ArrayList<>();
        eachQocEvent(aggregateId, (seq, event) -> {
            if (seq > threshold) {
                codec.decode(aggregateId, seq, event).ifPresent(result::add);
            }
        });
        return List.copyOf(result);
    }

    @Override
    public Seq lastSeq(String aggregateId) {
        if (aggregateId == null || aggregateId.isBlank()) return Seq.zero();
        long[] last = {0};
        eachQocEvent(aggregateId, (seq, event) -> last[0] = seq);
        return Seq.of(last[0]);
    }

    @Override
    public List<StoredEvent> historyOfType(String aggregateId, String type, Seq after) {
        if (aggregateId == null || aggregateId.isBlank() || type == null || type.isBlank()) return List.of();
        long threshold = after == null ? 0 : after.value();
        List<StoredEvent> result = new ArrayList<>();
        eachQocEvent(aggregateId, (seq, event) -> {
            if (seq <= threshold) return;
            Optional<StoredEvent> decoded = codec.decode(aggregateId, seq, event);
            if (decoded.isPresent() && type.equals(decoded.get().type())) {
                result.add(decoded.get());
            }
        });
        return List.copyOf(result);
    }

    private interface QocEventVisitor {
        void visit(long seq, SessionEvent event);
    }

    /** Visits QOC events with their 1-based QOC sequence; other event types are ignored. */
    private void eachQocEvent(String aggregateId, QocEventVisitor visitor) {
        long seq = 0;
        for (SessionEvent event : sessions.getEvents(aggregateId, EventFilter.all())) {
            if (!QocEventTypes.isQoc(event.getType())) continue;
            seq++;
            visitor.visit(seq, event);
        }
    }

    @Override
    public void deleteAggregate(String aggregateId) {
        if (aggregateId == null || aggregateId.isBlank()) {
            throw new IllegalArgumentException("aggregateId must not be blank");
        }
        sessions.delete(aggregateId);
    }

    @Override
    public void deleteOlderThan(Instant cutoff) {
        if (cutoff == null) return;
        sessions.deleteExpiredSessions(cutoff);
    }
}
