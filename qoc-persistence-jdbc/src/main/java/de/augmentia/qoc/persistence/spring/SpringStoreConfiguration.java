package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.adapter.sql.SqlStores;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.world.FileSystem;
import de.augmentia.oc.engine.core.wiring.Stores;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Wires the QOC store bundle on the Spring data source: the journal is the
 * Spring AI Session adapter, every other store stays the QOC JDBC store.
 */
@Configuration(proxyBeanMethods = false)
public class SpringStoreConfiguration {

    @Bean
    public Stores qocStores(DataSource dataSource, QocSessionJournal journal,
                            ObjectProvider<Clock> clock, ObjectProvider<FileSystem> fileSystem) {
        return SqlStores.create(dataSource,
                clock.getIfAvailable(SystemClock::new),
                fileSystem.getIfAvailable(),
                journal);
    }
}
