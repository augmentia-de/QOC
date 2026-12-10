package de.augmentia.qoc.host.config;

import de.augmentia.oc.engine.adapter.sql.SqlStores;
import de.augmentia.oc.engine.adapter.time.SystemClock;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.wiring.Stores;
import de.augmentia.qoc.persistence.spring.QocSessionJournal;
import de.augmentia.qoc.persistence.spring.SpringPersistenceConfiguration;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.SessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.jdbc.JdbcSessionRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import javax.sql.DataSource;
/**
 * Host wiring: one data source, the QOC schema, the Spring AI Session
 * repository and the QOC store bundle whose journal is the Spring Session log.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(QocProperties.class)
@Import(SpringPersistenceConfiguration.class)
public class HostPersistenceConfiguration {

    /**
     * Removes Spring Boot's welcome-page mappings: the SPA is served by the
     * application layer, and the welcome page would answer {@code POST /}
     * with 405 instead of 404.
     */
    /** Maps the ENGINE_* environment contract to engine.* properties before beans are created. */
    @Bean
    public static org.springframework.beans.factory.config.BeanFactoryPostProcessor engineEnvironmentMapping(
            org.springframework.core.env.ConfigurableEnvironment environment) {
        return beanFactory -> EngineEnvironmentPostProcessor.apply(environment);
    }

    @Bean
    public static org.springframework.beans.factory.config.BeanFactoryPostProcessor withoutWelcomePage() {
        return beanFactory -> {
            if (beanFactory instanceof org.springframework.beans.factory.support.BeanDefinitionRegistry registry) {
                for (String name : new String[]{"welcomePageHandlerMapping",
                        "welcomePageNotAcceptableHandlerMapping"}) {
                    if (registry.containsBeanDefinition(name)) registry.removeBeanDefinition(name);
                }
            }
        };
    }

    @Bean
    public Clock clock() {
        return new SystemClock();
    }

    /** Migrates the schema when the data source is created, before any dependent bean. */
    @Bean
    public static DataSourceInitializer dataSourceInitializer() {
        return new DataSourceInitializer();
    }

    @Bean
    public SessionRepository sessionRepository(DataSource dataSource) {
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

    /**
     * In memory/file mode the engine owns its stores, so the host reads the
     * same instances. In durable mode the journal is the Spring AI Session
     * adapter while every other store stays the QOC JDBC store.
     */
    @Bean
    public Stores qocStores(DataSource dataSource, QocSessionJournal journal, Clock clock,
            org.springframework.beans.factory.ObjectProvider<de.augmentia.oc.engine.http.Engine> engineProvider,
            @Value("${engine.storage:postgres}") String storage) {
        if ("memory".equalsIgnoreCase(storage) || "file".equalsIgnoreCase(storage)) {
            var engine = engineProvider.getObject();
            if (engine.qocEngine() != null && engine.qocEngine().stores() != null) {
                return engine.qocEngine().stores();
            }
        }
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
}
