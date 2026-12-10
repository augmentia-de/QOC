package de.augmentia.qoc.host.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Keeps the deployment contract of the Quarkus host: {@code ENGINE_*} environment
 * variables configure the {@code engine.*} properties ({@code ENGINE_WORKSPACE} →
 * {@code engine.workspace}, {@code ENGINE_MEMORY_ENABLED} → {@code engine.memory.enabled}).
 *
 * <p>Spring Boot only does that relaxed mapping for {@code @ConfigurationProperties};
 * the engine configuration is read with {@code @Value}. The mapped source sits right
 * after the system environment, so explicit properties still win and env vars still
 * override configuration files.</p>
 */
public final class EngineEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String PREFIX = "ENGINE_";
    static final String SOURCE_NAME = "engineEnvironmentVariables";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> mapped = map(environment.getSystemEnvironment());
        if (mapped.isEmpty()) return;
        environment.getPropertySources().addAfter(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new MapPropertySource(SOURCE_NAME, mapped));
    }

    /** Maps {@code ENGINE_A_B} to {@code engine.a.b}; explicit keys win. */
    static Map<String, Object> map(Map<String, ?> source) {
        Map<String, Object> mapped = new LinkedHashMap<>();
        source.forEach((name, value) -> {
            if (name == null || value == null || !name.startsWith(PREFIX)) return;
            String key = "engine." + name.substring(PREFIX.length())
                    .toLowerCase(Locale.ROOT).replace('_', '.');
            mapped.putIfAbsent(key, value);
        });
        return mapped;
    }
}
