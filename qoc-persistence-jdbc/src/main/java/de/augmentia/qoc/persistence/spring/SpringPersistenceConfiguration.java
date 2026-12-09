package de.augmentia.qoc.persistence.spring;

import org.springframework.ai.session.SessionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the QOC persistence adapters. The {@link SessionService}
 * itself is provided by the application (Spring AI session auto-configuration
 * or an explicit bean over a {@code SessionRepository}).
 */
@Configuration(proxyBeanMethods = false)
public class SpringPersistenceConfiguration {

    @Bean
    public QocEventCodec qocEventCodec() {
        return QocEventCodec.standard();
    }

    @Bean
    public QocSessionJournal qocSessionJournal(SessionService sessionService, QocEventCodec codec) {
        return new QocSessionJournal(sessionService, codec);
    }
}
