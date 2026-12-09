package de.augmentia.qoc.host.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.util.List;

/** Host configuration under {@code qoc.*}. */
@ConfigurationProperties(prefix = "qoc")
public record QocProperties(Engine engine, Models models, Retry retry, Ui ui,
                            Workflows workflows, Team team) {

    public QocProperties {
        if (engine == null) engine = new Engine(Path.of("workspace"), "postgres");
        if (models == null) models = new Models("granite4.2:3b");
        if (retry == null) retry = new Retry(4, List.of(429));
        if (ui == null) ui = new Ui(null);
        if (workflows == null) workflows = new Workflows(true, true);
        if (team == null) team = new Team(false, false);
    }

    public record Engine(Path workspace, String storage) {
        public Engine {
            if (workspace == null) workspace = Path.of("workspace");
            if (storage == null || storage.isBlank()) storage = "postgres";
        }
    }

    public record Models(String defaultModel) {
        public Models {
            if (defaultModel == null || defaultModel.isBlank()) defaultModel = "granite4.2:3b";
        }
    }

    public record Retry(int maxAttempts, List<Integer> onHttpCodes) {
        public Retry {
            if (maxAttempts < 1) maxAttempts = 1;
            onHttpCodes = onHttpCodes == null ? List.of(429) : List.copyOf(onHttpCodes);
        }
    }

    /** External UI root; environment variable {@code ENGINE_UI_DIR} wins when unset. */
    public record Ui(Path dir) {
    }

    public record Workflows(boolean enabled, boolean generateEnabled) {
    }

    /** {@code modulePresent} is the Strangler stand-in for the optional team module. */
    public record Team(boolean enabled, boolean modulePresent) {
        public boolean available() {
            return enabled && modulePresent;
        }
    }
}
