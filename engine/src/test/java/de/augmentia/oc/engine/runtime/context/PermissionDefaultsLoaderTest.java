package de.augmentia.oc.engine.runtime.context;

import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.model.Rule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionDefaultsLoaderTest {

    @TempDir
    Path temp;

    @Test
    void loadsRulesFromYaml() throws Exception {
        Path file = temp.resolve("permissions.yaml");
        Files.writeString(file, """
                build:
                  - action: read
                    resource: "*"
                    effect: ALLOW
                  - action: edit
                    resource: "*.env"
                    effect: ASK
                  - action: shell
                    resource: "*"
                    effect: DENY
                """);

        Map<String, List<Rule>> loaded = PermissionDefaultsLoader.load(file);

        assertThat(loaded).containsKey("build");
        assertThat(loaded.get("build")).containsExactly(
                new Rule("read", "*", Effect.ALLOW),
                new Rule("edit", "*.env", Effect.ASK),
                new Rule("shell", "*", Effect.DENY));
    }

    @Test
    void missingOrUnreadableFileFallsBack() {
        assertThat(PermissionDefaultsLoader.load(temp.resolve("missing.yaml"))).isNull();
        assertThat(PermissionDefaultsLoader.load(null)).isNull();
        assertThat(PermissionDefaultsLoader.loadClasspath(null)).isNull();
        assertThat(PermissionDefaultsLoader.loadClasspath("does-not-exist.yaml")).isNull();
    }
}
