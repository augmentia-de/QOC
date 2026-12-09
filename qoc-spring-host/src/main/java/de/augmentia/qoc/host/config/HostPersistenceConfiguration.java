package de.augmentia.qoc.host.config;

import de.augmentia.oc.engine.adapter.sql.SqlStores;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.qoc.persistence.spring.QocSessionJournal;
import de.augmentia.qoc.persistence.spring.SpringPersistenceConfiguration;
import org.flywaydb.core.Flyway;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.SessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.jdbc.JdbcSessionRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Host wiring: one data source, the QOC schema, the Spring AI Session
 * repository and the QOC store bundle whose journal is the Spring Session log.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(QocProperties.class)
@Import(SpringPersistenceConfiguration.class)
public class HostPersistenceConfiguration {

    @Bean
    public Clock clock() {
        return new SystemClock();
    }

    /** Runs the QOC (and team) schema migrations once at startup. */
    @Bean(initMethod = "migrate")
    public Flyway flyway(DataSource dataSource) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load();
    }

    @Bean
    public SessionRepository sessionRepository(DataSource dataSource, Flyway flyway) {
        initSessionSchema(dataSource);
        return JdbcSessionRepository.builder().dataSource(dataSource).build();
    }

    @Bean
    public de.augmentia.qoc.host.http.SessionAccess sessionAccess(Stores stores) {
        // Local mode until a Spring Security integration supplies the principal.
        return new de.augmentia.qoc.host.http.SessionAccess(stores.sessionReader(),
                de.augmentia.oc.engine.core.model.Principal::localAdmin);
    }

    @Bean
    public SessionService sessionService(SessionRepository sessionRepository) {
        return DefaultSessionService.builder().sessionRepository(sessionRepository).build();
    }

    @Bean
    public Stores qocStores(DataSource dataSource, QocSessionJournal journal, Clock clock, Flyway flyway) {
        Stores legacy = SqlStores.create(dataSource, clock, null);
        return new Stores(legacy.sessions(), legacy.sessionReader(), legacy.conversation(), journal,
                legacy.claims(), legacy.approvals(), legacy.instructions(), legacy.workspaces(),
                legacy.credentials(), legacy.snapshots(), legacy.toolOutputs(), legacy.toolCache());
    }

    @Bean
    @ConditionalOnBean(ChatModel.class)
    public de.augmentia.qoc.runtime.spring.SpringChatModelProvider springChatModelProvider(ChatModel chatModel) {
        return new de.augmentia.qoc.runtime.spring.SpringChatModelProvider(chatModel);
    }

    @Bean
    @ConditionalOnBean(ChatModel.class)
    public de.augmentia.oc.engine.core.port.runtime.DecisionModel decisionModel(ChatModel chatModel) {
        return new de.augmentia.qoc.runtime.spring.ChatModelDecisionModel(chatModel);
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
