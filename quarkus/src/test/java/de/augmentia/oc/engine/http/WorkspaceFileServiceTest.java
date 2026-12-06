package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.fs.NioFileSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceFileServiceTest {

    @TempDir
    Path temp;

    @Test
    void readsWritesListsDeletesAndZips() throws Exception {
        WorkspaceFileService service = service();
        service.createFile("notes.txt", "hello");
        assertThat(service.readFile("notes.txt")).isEqualTo("hello");
        assertThat(service.readFileBytes("notes.txt")).isEqualTo("hello".getBytes(StandardCharsets.UTF_8));
        assertThat(service.listFiles(".")).extracting(WorkspaceFileService.FileEntry::name)
                .contains("notes.txt");

        service.writeFile("notes.txt", "bye".getBytes(StandardCharsets.UTF_8));
        assertThat(service.readFile("notes.txt")).isEqualTo("bye");
        assertThat(service.zipDirectory(".")).isNotEmpty();

        service.deletePath("notes.txt");
        assertThat(Files.exists(temp.resolve("notes.txt"))).isFalse();
    }

    @Test
    void escapesAreRejected() {
        WorkspaceFileService service = service();
        assertThatThrownBy(() -> service.readFile("../outside.txt"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("escapes workspace");
        assertThatThrownBy(() -> service.writeFile("../outside.txt", new byte[]{1}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("escapes workspace");
        assertThatThrownBy(() -> service.deletePath("."))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void symlinksCannotEscapeTheWorkspace() throws Exception {
        Path outside = Files.createTempFile("qoc-outside-", ".txt");
        Files.writeString(outside, "secret");
        Files.createSymbolicLink(temp.resolve("escape.txt"), outside);
        WorkspaceFileService service = service();

        assertThatThrownBy(() -> service.readFile("escape.txt"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("escapes workspace");
        assertThatThrownBy(() -> service.writeFile("escape.txt", "changed".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("escapes workspace");
        assertThat(Files.readString(outside)).isEqualTo("secret");
    }

    @Test
    void nonAdminIsConfinedToUserWorkspace() throws Exception {
        Path user = Files.createDirectories(temp.resolve("user-ws/alice"));
        Files.writeString(user.resolve("own.txt"), "own");
        WorkspaceFileService service = service();

        assertThat(service.readFile("own.txt", "alice", false)).isEqualTo("own");
        assertThat(service.readFile("user-ws/alice/own.txt", "admin", true)).isEqualTo("own");
        assertThatThrownBy(() -> service.readFile("../bob.txt", "alice", false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private WorkspaceFileService service() {
        Path root = temp.toAbsolutePath().normalize();
        return new WorkspaceFileService(root, () -> root, new NioFileSystem(root));
    }
}
