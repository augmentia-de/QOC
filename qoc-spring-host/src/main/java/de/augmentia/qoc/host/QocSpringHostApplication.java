package de.augmentia.qoc.host;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Spring Boot host for the QOC engine. */
@SpringBootApplication
public class QocSpringHostApplication {

    public static void main(String[] args) {
        SpringApplication.run(QocSpringHostApplication.class, args);
    }
}
