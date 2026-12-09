package de.augmentia.qoc.host.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.util.List;

/** Host configuration under {@code qoc.*}. */
@ConfigurationProperties(prefix = "qoc")
public record QocProperties(Engine engine, Models models, Retry retry) {

    public QocProperties {
        if (engine == null) engine = new Engine(Path.of("workspace"), "postgres");
        if (models == null) models = new Models("granite4.2:3b");
        if (retry == null) retry = new Retry(4, List.of(429));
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
}
