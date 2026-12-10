package de.augmentia.qoc.host.config;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Runs the QOC (and team) migrations and initializes the Spring AI Session
 * schema as soon as the data source exists, before any dependent bean is
 * wired. Bean ordering alone would not guarantee that (a legacy producer can
 * ask for the database before the Flyway bean is instantiated).
 */
public final class DataSourceInitializer implements BeanPostProcessor {

    private final Set<DataSource> initialized =
            Collections.newSetFromMap(Collections.synchronizedMap(new IdentityHashMap<>()));

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof DataSource dataSource && this.initialized.add(dataSource)) {
            Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            initSessionSchema(dataSource);
        }
        return bean;
    }

    private static void initSessionSchema(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(
                    "org/springframework/ai/session/jdbc/schema-postgresql.sql"));
        } catch (SQLException e) {
            throw new IllegalStateException("cannot initialize the Spring AI Session schema", e);
        }
    }
}
