package de.augmentia.qoc.team.adapter;

import de.augmentia.qoc.team.domain.TeamPack;
import de.augmentia.qoc.team.store.TeamPackSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FileTeamPackSourceTest {

    @TempDir
    Path root;

    @Test
    void readsFileAndDirectoryLayouts() throws Exception {
        Files.writeString(root.resolve("one.json"), """
                {"id":"one","agents":[{"slot":"lead","lead":true,"name":"L","model":"auto"}]}
                """);
        Path dir = Files.createDirectories(root.resolve("two"));
        Files.writeString(dir.resolve("manifest.json"), """
                {"id":"two","agents":[{"slot":"lead","lead":true,"name":"L","model":"auto"}]}
                """);

        TeamPackSource source = TeamPackSourceFactory.directory(root);
        assertThat(source.find("one")).map(TeamPack::id).contains("one");
        assertThat(source.find("two")).map(TeamPack::id).contains("two");
        assertThat(source.ids()).containsExactlyInAnyOrder("one", "two");
        assertThat(source.find("missing")).isEmpty();
    }

    @Test
    void rejectsTraversalAndMissingRoot() {
        TeamPackSource source = TeamPackSourceFactory.directory(root);
        assertThat(source.find("../etc/passwd")).isEmpty();
        assertThat(source.find(".hidden")).isEmpty();
        assertThat(source.find(" ")).isEmpty();
        assertThat(TeamPackSourceFactory.directory(root.resolve("absent")).ids()).isEmpty();
        assertThat(TeamPackSourceFactory.create("file:" + root).find("one")).isEmpty();
        assertThat(TeamPackSourceFactory.create(null).find("missing")).isEmpty();
    }

    @Test
    void malformedManifestReportsFailure() throws Exception {
        Files.writeString(root.resolve("broken.json"), "{not json");
        TeamPackSource source = TeamPackSourceFactory.directory(root);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> source.find("broken"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void classpathSourceRejectsInvalidIdsAndListsNothing() {
        TeamPackSource source = TeamPackSourceFactory.classpath();
        assertThat(source.find(null)).isEmpty();
        assertThat(source.find("")).isEmpty();
        assertThat(source.find("a/b")).isEmpty();
        assertThat(source.ids()).isEmpty();
        assertThat(TeamPackSourceFactory.ids(null)).isEmpty();
        assertThat(TeamPackSourceFactory.ids(source)).isEmpty();
    }

    @Test
    void shippedPackIsReadableThroughFactory() {
        assertThat(TeamPackSourceFactory.classpath().find("coding-team")).isPresent();
        List<String> ids = TeamPackSourceFactory.classpath(Thread.currentThread().getContextClassLoader()).ids();
        assertThat(ids).isEmpty();
    }
}
