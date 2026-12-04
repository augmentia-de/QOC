package de.augmentia.oc.engine.runtime.tool.fs;

import de.augmentia.oc.engine.adapter.fs.NioFileSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Security boundaries for {@link FileAccess}: traversal and symlink escapes must
 * be reported as external, so the permission chain can deny them before any
 * read/write happens.
 */
class FileAccessSecurityTest {

    @TempDir
    Path temp;

    @Test
    void parentTraversalIsExternal() throws Exception {
        Path workspace = Files.createDirectories(temp.resolve("workspace"));
        Files.writeString(temp.resolve("outside.txt"), "secret");

        FileAccess access = new FileAccess(new NioFileSystem(workspace), workspace, workspace);
        FileAccess.Resolved resolved = access.resolve("../outside.txt", false);

        assertThat(resolved.external()).isTrue();
        assertThat(resolved.absolute()).isEqualTo(temp.resolve("outside.txt").toRealPath());
    }

    @Test
    void symlinkEscapeIsExternal() throws Exception {
        Path workspace = Files.createDirectories(temp.resolve("workspace"));
        Path outside = Files.createDirectories(temp.resolve("outside"));
        Files.writeString(outside.resolve("secret.txt"), "secret");
        Files.createSymbolicLink(workspace.resolve("link"), outside);

        FileAccess access = new FileAccess(new NioFileSystem(workspace), workspace, workspace);
        FileAccess.Resolved resolved = access.resolve("link/secret.txt", false);

        assertThat(resolved.external()).isTrue();
        assertThat(resolved.absolute()).isEqualTo(outside.resolve("secret.txt").toRealPath());
    }

    @Test
    void normalisedPathInsideWorkspaceIsInternal() throws Exception {
        Path workspace = Files.createDirectories(temp.resolve("workspace"));
        Files.createDirectories(workspace.resolve("sub"));
        Files.writeString(workspace.resolve("sub/inside.txt"), "ok");

        FileAccess access = new FileAccess(new NioFileSystem(workspace), workspace, workspace);
        FileAccess.Resolved resolved = access.resolve("sub/../sub/inside.txt", false);

        assertThat(resolved.external()).isFalse();
        assertThat(resolved.absolute()).isEqualTo(workspace.resolve("sub/inside.txt").toRealPath());
    }
}
