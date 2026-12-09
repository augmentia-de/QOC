package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.adapter.sql.SqlClaims;
import de.augmentia.oc.engine.adapter.sql.SqlSessions;
import de.augmentia.oc.engine.adapter.sql.SqlStores;
import de.augmentia.oc.engine.contract.Contracts;
import de.augmentia.oc.engine.contract.PostgresSupport;
import de.augmentia.oc.engine.core.model.Claim;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.wiring.Stores;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring journal inside the QOC store bundle on PostgreSQL, plus the claim
 * semantics that must survive the migration (exclusive claim, fencing,
 * durable resume counter, multi-instance).
 */
class SpringStoresPostgresTest {

    private static DataSource dataSource;
    private Stores stores;

    @BeforeEach
    void setUp() {
        dataSource = PostgresSupport.dataSource();
        var sessions = DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .build();
        var journal = new QocSessionJournal(sessions, QocEventCodec.standard());
        stores = SqlStores.create(dataSource, null, null, journal);
    }

    @Test
    void storesUseTheSpringJournalForAppendsAndCastsToTheQocPort() {
        String aggregate = "stores-" + java.util.UUID.randomUUID();
        Seq seq = stores.journal().append(new de.augmentia.oc.engine.core.model.EventDraft(aggregate, 1,
                new SessionEvent.ExecutionStarted(SessionId.create())));

        assertThat(seq).isEqualTo(Seq.of(1));
        assertThat(stores.journal().history(aggregate, Seq.zero())).hasSize(1);
        assertThat(stores.journal()).isInstanceOf(QocSessionJournal.class);
    }

    @Test
    void aClaimIsExclusiveAcrossInstances() throws Exception {
        SessionId session = newSession();
        SqlClaims first = new SqlClaims(dataSource);
        SqlClaims second = new SqlClaims(dataSource);
        Instant now = Instant.parse("2026-12-09T10:00:00Z");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Claim>> futures = new ArrayList<>();
            for (SqlClaims claims : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return claims.acquire(session, now).orElse(null);
                }));
            }
            start.countDown();
            List<Claim> results = new ArrayList<>();
            for (Future<Claim> future : futures) {
                results.add(future.get());
            }
            assertThat(results).filteredOn(java.util.Objects::nonNull).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void staleHolderCannotReleaseOrRenewTheNewClaim() {
        SessionId session = newSession();
        SqlClaims oldHolder = new SqlClaims(dataSource);
        SqlClaims newHolder = new SqlClaims(dataSource);
        Instant t0 = Instant.parse("2026-12-09T10:00:00Z");

        Claim first = oldHolder.acquire(session, t0).orElseThrow();
        assertThat(first.resumeAttempts()).isZero();
        assertThat(oldHolder.releaseIfClaimedAt(session, t0)).isTrue();

        Claim second = newHolder.acquire(session, t0.plusSeconds(1)).orElseThrow();
        assertThat(second.resumeAttempts()).isEqualTo(1);

        assertThat(oldHolder.releaseIfClaimedAt(session, t0))
                .as("stale release must not delete the new claim")
                .isFalse();
        assertThat(oldHolder.renew(session, t0, t0.plusSeconds(5)))
                .as("stale renew must not move the new claim")
                .isFalse();
        assertThat(newHolder.open()).anyMatch(claim -> claim.sessionId().equals(session));
    }

    @Test
    void resumeCounterIsDurableAcrossRelease() {
        SessionId session = newSession();
        SqlClaims claims = new SqlClaims(dataSource);
        Instant now = Instant.parse("2026-12-09T10:00:00Z");

        int previous = -1;
        for (int i = 0; i < 3; i++) {
            Claim claim = claims.acquire(session, now.plusSeconds(i)).orElseThrow();
            assertThat(claim.resumeAttempts()).isGreaterThan(previous);
            previous = claim.resumeAttempts();
            claims.release(session);
        }
    }

    private SessionId newSession() {
        SessionId id = SessionId.create();
        new SqlSessions(dataSource).put(Contracts.sessionInfo(id));
        return id;
    }
}
