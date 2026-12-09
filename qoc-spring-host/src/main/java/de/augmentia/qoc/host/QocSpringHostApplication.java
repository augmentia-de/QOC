package de.augmentia.qoc.host;

import de.augmentia.qoc.host.legacy.JaxRsBridgeConfiguration;
import de.augmentia.qoc.host.legacy.LegacyBridgeConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/** Spring Boot host for the QOC engine. */
@SpringBootApplication
@Import({LegacyBridgeConfiguration.class, JaxRsBridgeConfiguration.class})
public class QocSpringHostApplication {

    public static void main(String[] args) {
        SpringApplication.run(QocSpringHostApplication.class, args);
    }
}
