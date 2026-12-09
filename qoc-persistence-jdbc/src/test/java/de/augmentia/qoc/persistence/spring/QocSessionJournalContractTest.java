package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.InboxId;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.StoredEvent;
import de.augmentia.oc.engine.core.port.store.Journal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code JournalContract} scenarios from {@code engine} run against the
 * Spring Session adapter. The contract class is package-private in the engine
 * test jar, so the scenarios are mirrored here with identical assertions.
 */
class QocSessionJournalContractTest {

    private Journal journal;
    private DefaultSessionService sessions;

    @BeforeEach
    void setUp() {
        sessions = DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
        journal = new QocSessionJournal(sessions, QocEventCodec.standard());
    }

    @Test
    void appendAssignsGaplessSequencesPerAggregate() {
        String first = aggregate();
        String second = aggregate();

        assertThat(journal.append(draft(first))).isEqualTo(Seq.of(1));
        assertThat(journal.append(draft(first))).isEqualTo(Seq.of(2));
        assertThat(journal.append(draft(second))).isEqualTo(Seq.of(1));
        assertThat(journal.append(draft(first))).isEqualTo(Seq.of(3));
    }

    @Test
    void historyIsExclusiveAfterAndPerAggregate() {
        String session = aggregate();
        journal.append(draft(session));
        journal.append(draft(session));
        journal.append(draft(aggregate()));

        List<StoredEvent> all = journal.history(session, Seq.zero());
        assertThat(all).extracting(event -> event.seq().value()).containsExactly(1L, 2L);

        List<StoredEvent> afterFirst = journal.history(session, Seq.of(1));
        assertThat(afterFirst).hasSize(1);
        assertThat(afterFirst.getFirst().seq()).isEqualTo(Seq.of(2));
    }

    @Test
    void historyOfTypeFiltersByEventType() {
        String session = aggregate();
        journal.append(draft(session, "ExecutionStarted"));
        journal.append(draft(session, "InboxDelivered"));
        journal.append(draft(session, "ExecutionStarted"));

        assertThat(journal.historyOfType(session, "ExecutionStarted", Seq.zero())).hasSize(2);
        assertThat(journal.historyOfType(session, "InboxDelivered", Seq.zero())).hasSize(1);
        assertThat(journal.historyOfType(session, "Unknown", Seq.zero())).isEmpty();
    }

    @Test
    void appendAllReturnsSequencesInOrder() {
        String session = aggregate();
        List<Seq> sequences = journal.appendAll(List.of(draft(session), draft(session), draft(aggregate())));
        assertThat(sequences).containsExactly(Seq.of(1), Seq.of(2), Seq.of(1));
    }

    @Test
    void storedEventCarriesTypeVersionAndPayload() {
        String session = aggregate();
        Seq seq = journal.append(draft(session));
        StoredEvent event = journal.history(session, Seq.zero()).getFirst();
        assertThat(event.seq()).isEqualTo(seq);
        assertThat(event.type()).isEqualTo("ExecutionStarted");
        assertThat(event.version()).isEqualTo(1);
        assertThat(event.payload()).isInstanceOf(SessionEvent.ExecutionStarted.class);
    }

    @Test
    void lastSeqTracksTheNewestAppend() {
        String session = aggregate();
        assertThat(journal.lastSeq(session)).isEqualTo(Seq.zero());
        journal.appendAll(List.of(draft(session), draft(session)));
        assertThat(journal.lastSeq(session)).isEqualTo(Seq.of(2));
    }

    @Test
    void deleteAggregateRemovesTheWholeHistory() {
        String session = aggregate();
        journal.append(draft(session));
        journal.deleteAggregate(session);
        assertThat(journal.history(session, Seq.zero())).isEmpty();
        assertThat(journal.lastSeq(session)).isEqualTo(Seq.zero());
    }

    @Test
    void concurrentAppendsStayUniqueAndGapless() throws Exception {
        String session = aggregate();
        int writers = 2;
        int perWriter = 10;
        ExecutorService pool = Executors.newFixedThreadPool(writers);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<List<Seq>>> futures = new ArrayList<>();
            for (int w = 0; w < writers; w++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    List<Seq> seqs = new ArrayList<>();
                    for (int i = 0; i < perWriter; i++) {
                        seqs.add(journal.append(draft(session)));
                    }
                    return seqs;
                }));
            }
            start.countDown();
            Set<Long> all = new HashSet<>();
            for (Future<List<Seq>> future : futures) {
                for (Seq seq : future.get()) {
                    assertThat(all.add(seq.value())).as("duplicate sequence " + seq.value()).isTrue();
                }
            }
            assertThat(all).containsExactlyInAnyOrderElementsOf(
                    java.util.stream.LongStream.rangeClosed(1, writers * perWriter).boxed().toList());
        } finally {
            pool.shutdownNow();
        }
    }

    private static String aggregate() {
        return "contract-" + UUID.randomUUID();
    }

    private static EventDraft draft(String aggregate) {
        return draft(aggregate, "ExecutionStarted");
    }

    private static EventDraft draft(String aggregate, String type) {
        var payload = switch (type) {
            case "InboxDelivered" -> new SessionEvent.InboxDelivered(SessionId.create(), InboxId.create());
            case "ExecutionStarted" -> new SessionEvent.ExecutionStarted(SessionId.create());
            default -> throw new IllegalArgumentException(type);
        };
        return new EventDraft(aggregate, 1, payload);
    }
}
