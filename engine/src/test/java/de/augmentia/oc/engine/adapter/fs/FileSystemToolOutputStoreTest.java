package de.augmentia.oc.engine.adapter.fs;

import de.augmentia.oc.engine.core.model.ArtifactRef;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSystemToolOutputStoreTest {

    @TempDir
    Path temp;

    @Test
    void savesFindsLoadsAndSweeps() {
        FileSystemToolOutputStore store = new FileSystemToolOutputStore(temp);
        SessionId session = SessionId.create();

        ArtifactRef saved = store.save(session, "call-1", "hello".getBytes());
        assertThat(saved.session()).isEqualTo(session);
        assertThat(saved.size()).isEqualTo(5);
        assertThat(saved.mediaType()).contains("text/plain");
        assertThat(saved.sha256()).isNotBlank();

        Option<ArtifactRef> found = store.find(session, saved.id());
        assertThat(found.isPresent()).isTrue();
        assertThat(found.orElseThrow().sha256()).isEqualTo(saved.sha256());
        assertThat(store.load(session, saved.id())).isEqualTo("hello".getBytes());

        store.sweep(Instant.now().plusSeconds(60));
        assertThat(store.find(session, saved.id()).isEmpty()).isTrue();
    }

    @Test
    void deleteBySessionIsScoped() {
        FileSystemToolOutputStore store = new FileSystemToolOutputStore(temp);
        SessionId first = SessionId.create();
        SessionId second = SessionId.create();
        ArtifactRef firstArtifact = store.save(first, "call-1", "one".getBytes());
        ArtifactRef secondArtifact = store.save(second, "call-2", "two".getBytes());

        store.deleteBySession(first);

        assertThat(store.find(first, firstArtifact.id()).isEmpty()).isTrue();
        assertThat(store.find(second, secondArtifact.id()).isPresent()).isTrue();
    }

    @Test
    void unknownArtifactIsReported() {
        FileSystemToolOutputStore store = new FileSystemToolOutputStore(temp);
        SessionId session = SessionId.create();

        assertThat(store.find(session, "missing").isEmpty()).isTrue();
        assertThatThrownBy(() -> store.load(session, "missing"))
                .isInstanceOf(IllegalStateException.class);
    }
}
