package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SnapshotId;
import de.augmentia.oc.engine.core.port.store.ConversationStore;
import de.augmentia.oc.engine.core.port.store.SnapshotStore;
import de.augmentia.oc.engine.runtime.session.revert.Revert;
import de.augmentia.oc.engine.runtime.session.revert.RevertResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Captures workspace snapshots before a user turn and restores them on revert.
 * Kept separate from {@link Engine} so the snapshot budget and path policy can
 * be tested without starting a session.
 */
public final class SnapshotService {

    private static final Logger LOG = Logger.getLogger(SnapshotService.class.getName());

    static final int MAX_SNAPSHOT_FILES = 2_000;
    static final long MAX_SNAPSHOT_FILE_BYTES = 1_048_576;
    static final long MAX_SNAPSHOT_TOTAL_BYTES = 20L * 1024 * 1024;

    private record Captured(SnapshotId id, List<Path> paths) {}

    private final Supplier<Path> workspace;
    private final BooleanSupplier enabled;
    private final SnapshotStore snapshots;
    private final Revert revert;
    private final ConversationStore conversation;
    private final Predicate<SessionId> running;
    private final ConcurrentHashMap<SessionId, Captured> captured = new ConcurrentHashMap<>();

    public SnapshotService(Supplier<Path> workspace, BooleanSupplier enabled,
                           SnapshotStore snapshots, Revert revert,
                           ConversationStore conversation, Predicate<SessionId> running) {
        this.workspace = workspace == null ? () -> Path.of(".") : workspace;
        this.enabled = enabled == null ? () -> false : enabled;
        this.snapshots = snapshots;
        this.revert = revert;
        this.conversation = conversation;
        this.running = running == null ? ignored -> false : running;
    }

    /** Deletes the snapshot captured for a session, if any. */
    public void deleteSession(SessionId session) {
        if (session == null) return;
        Captured previous = captured.remove(session);
        if (previous != null) deleteQuietly(previous.id());
    }

    public void capture(SessionId session) {
        if (session == null || snapshots == null || !enabled.getAsBoolean()) return;
        try {
            List<Path> paths = workspaceFiles();
            if (paths.isEmpty()) return;
            SnapshotId snapshot = snapshots.capture(paths);
            Captured previous = captured.put(session, new Captured(snapshot, paths));
            if (previous != null && !previous.id().equals(snapshot)) {
                deleteQuietly(previous.id());
            }
        } catch (RuntimeException e) {
            captured.remove(session);
            LOG.warning("snapshot capture failed for " + session.value() + ": " + e.getMessage());
        }
    }

    /**
     * Reverts the last user turn: restores the pre-turn snapshot, deletes the
     * conversation messages at and after the boundary and commits the revert
     * event. The event log stays append-only.
     */
    public RevertResult revert(SessionId session) {
        if (session == null) return new RevertResult.Failed("session is required");
        if (running.test(session)) throw new IllegalStateException("session is currently running");
        if (conversation == null || revert == null) {
            return new RevertResult.Failed("revert is not configured");
        }
        List<Message> messages = conversation.messages(session, Seq.zero());
        MessageId boundary = null;
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i) instanceof Message.UserMessage user) {
                boundary = user.id();
                break;
            }
        }
        if (boundary == null) return new RevertResult.Failed("no user message to revert");
        Option<Seq> seq = conversation.seqOf(session, boundary);
        if (seq.isEmpty()) return new RevertResult.Failed("revert boundary not found");

        Captured previous = captured.remove(session);
        Option<SnapshotId> snapshot = previous == null ? Option.none() : Option.some(previous.id());
        List<Path> paths = previous == null ? List.of() : previous.paths();
        RevertResult result = revert.commit(session, boundary, snapshot, paths);
        if (result instanceof RevertResult.Failed) {
            if (previous != null) captured.put(session, previous);
            return result;
        }
        conversation.deleteFrom(session, seq.orElseThrow());
        if (previous != null) deleteQuietly(previous.id());
        return result;
    }

    private List<Path> workspaceFiles() {
        Path root = workspace.get().toAbsolutePath().normalize();
        List<Path> paths = new ArrayList<>();
        try (var stream = Files.walk(root)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> !snapshotExcluded(root.relativize(path)))
                    .filter(path -> {
                        try {
                            return Files.size(path) <= MAX_SNAPSHOT_FILE_BYTES;
                        } catch (IOException e) {
                            return false;
                        }
                    })
                    .limit(MAX_SNAPSHOT_FILES)
                    .forEach(paths::add);
        } catch (IOException e) {
            LOG.warning("snapshot scan failed: " + e.getMessage());
            return List.of();
        }
        long total = 0;
        for (Path path : paths) {
            try {
                total += Files.size(path);
            } catch (IOException e) {
                return List.of();
            }
            if (total > MAX_SNAPSHOT_TOTAL_BYTES) {
                LOG.warning("workspace exceeds the snapshot budget; revert will not restore files");
                return List.of();
            }
        }
        return paths;
    }

    private static boolean snapshotExcluded(Path relative) {
        for (Path part : relative) {
            String name = part.toString();
            if (name.startsWith(".") || name.equals("node_modules") || name.equals("target")
                    || name.equals("data") || name.equals("settings.json")) {
                return true;
            }
        }
        return false;
    }

    private void deleteQuietly(SnapshotId snapshot) {
        try {
            snapshots.delete(snapshot);
        } catch (RuntimeException e) {
            LOG.warning("cannot delete snapshot " + snapshot.value() + ": " + e.getMessage());
        }
    }
}
