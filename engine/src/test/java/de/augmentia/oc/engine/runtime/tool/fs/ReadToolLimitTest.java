package de.augmentia.oc.engine.runtime.tool.fs;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.port.world.FileSystem;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReadToolLimitTest {

    @Test
    void oversizedFileIsRejectedBeforeItIsRead() {
        FileSystem fs = new FileSystem() {
            @Override public byte[] read(Path path) {
                throw new AssertionError("read must not be called for an oversized file");
            }
            @Override public String readText(Path path) { throw new AssertionError("unexpected readText"); }
            @Override public void write(Path path, byte[] content) { throw new AssertionError("unexpected write"); }
            @Override public void delete(Path path) { throw new AssertionError("unexpected delete"); }
            @Override public FileStat stat(Path path) {
                return new FileStat(path, false, ReadTool.MAX_INPUT_BYTES + 1, java.time.Instant.EPOCH);
            }
            @Override public List<Path> list(Path directory) { return List.of(); }
            @Override public List<Path> glob(Path root, String pattern) { return List.of(); }
            @Override public List<SearchMatch> search(Path root, String regex) { return List.of(); }
            @Override public Path realPath(Path path) { return path; }
        };
        FileAccess access = new FileAccess(fs, Path.of("/workspace"), Path.of("/workspace"));

        var outcome = ReadTool.execute(fs, access, JsonValue.of(java.util.Map.of(
                "path", JsonValue.of("huge.log"))));

        assertThat(outcome).isInstanceOf(de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Failed.class);
        assertThat(((de.augmentia.oc.engine.core.contract.tool.ToolOutcome.Failed) outcome).error().message())
                .contains("too large");
    }
}
