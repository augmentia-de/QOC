package de.augmentia.oc.engine.http;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Periodic consistency check between the journal and the conversation
 * projection. Drift on a session that is currently executing is skipped;
 * auto-rebuild is opt-in because a rebuild is a destructive projection write.
 */
public final class ProjectionDriftMonitor implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(ProjectionDriftMonitor.class.getName());

    public interface Scanner {
        List<Engine.ProjectionDrift> scan(int limit);
    }

    public interface Repairer {
        void rebuild(String sessionId);
    }

    public interface Activity {
        boolean isActive(String sessionId);
    }

    private final int limit;
    private final boolean autoRebuild;
    private final Scanner scanner;
    private final Repairer repairer;
    private final Activity activity;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "qoc-projection-drift");
        thread.setDaemon(true);
        return thread;
    });

    public ProjectionDriftMonitor(int limit, boolean autoRebuild, Scanner scanner,
                                  Repairer repairer, Activity activity) {
        if (scanner == null || repairer == null || activity == null) {
            throw new IllegalArgumentException("scanner, repairer and activity must not be null");
        }
        this.limit = Math.max(1, limit);
        this.autoRebuild = autoRebuild;
        this.scanner = scanner;
        this.repairer = repairer;
        this.activity = activity;
    }

    public void start(long intervalSeconds) {
        start(intervalSeconds, 0);
    }

    /**
     * @param startupDelaySeconds delay before the first check; lets recovery
     *                            and the first requests settle after a restart
     */
    public void start(long intervalSeconds, long startupDelaySeconds) {
        long interval = Math.max(1, intervalSeconds);
        if (startupDelaySeconds > 0) {
            scheduler.schedule(this::runOnce, startupDelaySeconds, TimeUnit.SECONDS);
        }
        scheduler.scheduleWithFixedDelay(this::runOnce, interval, interval, TimeUnit.SECONDS);
    }

    /** Runs one check after the delay, then releases the scheduler. */
    public void runOnceAfter(long delaySeconds) {
        scheduler.schedule(() -> {
            try {
                runOnce();
            } finally {
                close();
            }
        }, Math.max(0, delaySeconds), TimeUnit.SECONDS);
    }

    /** Runs one check; package-private for tests. */
    void runOnce() {
        try {
            List<Engine.ProjectionDrift> drift = scanner.scan(limit);
            List<Engine.ProjectionDrift> inactive = drift.stream()
                    .filter(candidate -> candidate.verification().canRebuild())
                    .filter(candidate -> !activity.isActive(candidate.sessionId()))
                    .toList();
            if (inactive.isEmpty()) return;
            LOG.warning("projection drift detected in " + inactive.size() + " session(s)");
            if (!autoRebuild) return;
            int rebuilt = 0;
            for (Engine.ProjectionDrift candidate : inactive) {
                try {
                    repairer.rebuild(candidate.sessionId());
                    rebuilt++;
                } catch (RuntimeException e) {
                    LOG.warning("cannot rebuild projection for "
                            + candidate.sessionId() + ": " + e.getMessage());
                }
            }
            LOG.info("rebuilt " + rebuilt + " drifted projection(s)");
        } catch (RuntimeException e) {
            LOG.warning("projection drift check failed: " + e.getMessage());
        }
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
    }
}
