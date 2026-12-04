package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.memory.InMemoryConversationStore;
import de.augmentia.oc.engine.adapter.memory.InMemoryJournal;
import de.augmentia.oc.engine.adapter.memory.RuntimeState;
import de.augmentia.oc.engine.core.model.FileDiff;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SnapshotId;
import de.augmentia.oc.engine.core.port.store.SnapshotStore;
import de.augmentia.oc.engine.runtime.session.revert.Revert;
import de.augmentia.oc.engine.runtime.session.revert.RevertResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnapshotServiceTest {

    @TempDir
    Path workspace;

    @Test
    void capturesOnlyRegularWorkspaceFilesAndReplacesPreviousSnapshot() throws Exception {
        Files.writeString(workspace.resolve("keep.txt"), "keep");
        Files.createDirectories(workspace.resolve("target"));
        Files.writeString(workspace.resolve("target/generated.txt"), "generated");
        Files.createDirectories(workspace.resolve("data"));
        Files.writeString(workspace.resolve("data/private.txt"), "private");
        Files.writeString(workspace.resolve(".hidden"), "hidden");

        RecordingSnapshots snapshots = new RecordingSnapshots();
        SnapshotService service = new SnapshotService(() -> workspace, () -> true,
                snapshots, null, null, ignored -> false);
        SessionId session = SessionId.create();

        service.capture(session);

        assertEquals(1, snapshots.captured.size());
        assertTrue(snapshots.captured.get(0).stream()
                .anyMatch(path -> path.endsWith("keep.txt")));
        assertFalse(snapshots.captured.get(0).stream()
                .anyMatch(path -> path.toString().contains("target")));
        assertFalse(snapshots.captured.get(0).stream()
                .anyMatch(path -> path.toString().contains("data")));
        assertFalse(snapshots.captured.get(0).stream()
                .anyMatch(path -> path.toString().contains(".hidden")));

        SnapshotId first = snapshots.last;
        service.capture(session);
        assertEquals(2, snapshots.captured.size());
        assertEquals(List.of(first), snapshots.deleted);
    }

    @Test
    void revertRestoresLastSnapshotAndTruncatesConversation() {
        RecordingSnapshots snapshots = new RecordingSnapshots();
        InMemoryConversationStore conversation = new InMemoryConversationStore(new RuntimeState());
        Revert revert = new Revert(new InMemoryJournal(new RuntimeState()),
                Option.some(snapshots), Option.none());
        SnapshotService service = new SnapshotService(() -> workspace, () -> true,
                snapshots, revert, conversation, ignored -> false);
        SessionId session = SessionId.create();

        MessageId firstId = MessageId.create();
        MessageId secondId = MessageId.create();
        conversation.insert(session, Seq.of(1), new Message.UserMessage(firstId, "first",
                List.of(), List.of(), List.of(), Map.of(), Instant.now()));
        conversation.insert(session, Seq.of(2), new Message.UserMessage(secondId, "second",
                List.of(), List.of(), List.of(), Map.of(), Instant.now()));

        try {
            Files.writeString(workspace.resolve("keep.txt"), "keep");
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        service.capture(session);

        RevertResult result = service.revert(session);

        assertInstanceOf(RevertResult.Committed.class, result);
        assertEquals(1, conversation.messages(session, Seq.zero()).size());
        assertEquals(firstId, conversation.messages(session, Seq.zero()).get(0).id());
        assertEquals(List.of(snapshots.last), snapshots.restored);
    }

    private static final class RecordingSnapshots implements SnapshotStore {
        private final List<List<Path>> captured = new ArrayList<>();
        private final List<SnapshotId> deleted = new ArrayList<>();
        private final List<SnapshotId> restored = new ArrayList<>();
        private SnapshotId last;

        @Override
        public SnapshotId capture(List<Path> paths) {
            captured.add(List.copyOf(paths));
            last = SnapshotId.create();
            return last;
        }

        @Override
        public void restore(SnapshotId snapshot, List<Path> paths) {
            restored.add(snapshot);
        }

        @Override
        public void delete(SnapshotId snapshot) {
            deleted.add(snapshot);
        }

        @Override
        public List<FileDiff> diff(SnapshotId from, SnapshotId to) {
            return List.of();
        }
    }
}
