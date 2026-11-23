package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.memory.InMemorySessionStore;
import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Location;
import de.augmentia.oc.engine.core.model.Money;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.oc.engine.core.model.TokenCount;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The parent token update of parallel subagents is a read-modify-write. These
 * tests pin the locking contract that prevents lost updates.
 */
class EngineSubagentUsageTest {

    @Test
    void concurrentUsageUpdatesAreAccumulatedWithoutLostUpdates() throws Exception {
        InMemorySessionStore sessions = new InMemorySessionStore(null);
        SessionId parent = SessionId.create();
        sessions.put(session(parent, TokenCount.zero()));

        ReentrantLock lock = new ReentrantLock();
        int workers = 8;
        int updatesPerWorker = 100;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(workers);
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            for (int i = 0; i < workers; i++) {
                executor.submit(() -> {
                    try {
                        start.await();
                        for (int update = 0; update < updatesPerWorker; update++) {
                            Engine.accumulateSubagentUsage(sessions, parent, 1, 2,
                                    Instant.now(), lock);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            start.countDown();
            assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }

        TokenCount tokens = sessions.info(parent).orElseThrow().tokens();
        assertThat(tokens.input()).isEqualTo((long) workers * updatesPerWorker);
        assertThat(tokens.output()).isEqualTo((long) workers * updatesPerWorker * 2);
    }

    @Test
    void zeroUsageAndUnknownParentAreNoOps() {
        InMemorySessionStore sessions = new InMemorySessionStore(null);
        SessionId parent = SessionId.create();
        sessions.put(session(parent, TokenCount.of(3, 4)));
        ReentrantLock lock = new ReentrantLock();

        Engine.accumulateSubagentUsage(sessions, parent, 0, 0, Instant.now(), lock);
        Engine.accumulateSubagentUsage(sessions, SessionId.create(), 1, 1, Instant.now(), lock);
        Engine.accumulateSubagentUsage(null, parent, 1, 1, Instant.now(), lock);

        TokenCount tokens = sessions.info(parent).orElseThrow().tokens();
        assertThat(tokens).isEqualTo(TokenCount.of(3, 4));
    }

    private static SessionInfo session(SessionId id, TokenCount tokens) {
        Location location = new Location(Path.of(".").toAbsolutePath(), ProjectId.create(), Option.none());
        Instant now = Instant.now();
        return new SessionInfo(id, location.projectId(), location, "test", AgentId.create(),
                Option.none(), List.of(), Money.zero(), tokens, now, now,
                Option.none(), Option.none(), 0, Option.none(), "");
    }
}
