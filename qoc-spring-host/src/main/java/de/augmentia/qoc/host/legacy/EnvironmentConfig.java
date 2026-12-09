package de.augmentia.qoc.host.legacy;

import jakarta.inject.Inject;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigValue;
import org.eclipse.microprofile.config.spi.ConfigSource;
import org.eclipse.microprofile.config.spi.Converter;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * MicroProfile {@link Config} on the Spring {@link Environment}, for the
 * legacy Quarkus components that take a {@code Config} in their constructor.
 */
public final class EnvironmentConfig implements Config {

    private final Environment environment;

    public EnvironmentConfig(Environment environment) {
        if (environment == null) throw new IllegalArgumentException("environment must not be null");
        this.environment = environment;
    }

    @Override
    public <T> T getValue(String propertyName, Class<T> propertyType) {
        T value = environment.getProperty(propertyName, propertyType);
        if (value == null) {
            throw new NoSuchElementException("no config value for " + propertyName);
        }
        return value;
    }

    @Override
    public <T> Optional<T> getOptionalValue(String propertyName, Class<T> propertyType) {
        return Optional.ofNullable(environment.getProperty(propertyName, propertyType));
    }

    @Override
    public Iterable<String> getPropertyNames() {
        Set<String> names = new LinkedHashSet<>();
        if (!(this.environment instanceof ConfigurableEnvironment configurable)) return names;
        for (PropertySource<?> source : configurable.getPropertySources()) {
            if (source instanceof EnumerablePropertySource<?> enumerable) {
                names.addAll(List.of(enumerable.getPropertyNames()));
            }
        }
        return names;
    }

    @Override
    public Iterable<ConfigSource> getConfigSources() {
        return List.of();
    }

    @Override
    public ConfigValue getConfigValue(String propertyName) {
        String value = this.environment.getProperty(propertyName);
        return new ConfigValue() {
            @Override
            public String getName() {
                return propertyName;
            }

            @Override
            public String getValue() {
                return value;
            }

            @Override
            public String getRawValue() {
                return value;
            }

            @Override
            public String getSourceName() {
                return "spring-environment";
            }

            @Override
            public int getSourceOrdinal() {
                return 0;
            }
        };
    }

    @Override
    public <T> Optional<Converter<T>> getConverter(Class<T> forType) {
        return Optional.empty();
    }

    @Override
    public <T> T unwrap(Class<T> type) {
        if (type.isInstance(this)) return type.cast(this);
        if (type.isInstance(this.environment)) return type.cast(this.environment);
        throw new IllegalArgumentException("cannot unwrap to " + type.getName());
    }
}
