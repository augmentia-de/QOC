package de.augmentia.qoc.host.legacy;

import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Strangler Fig S2: serves the legacy JAX-RS resources through Spring MVC. */
@Configuration(proxyBeanMethods = false)
public class JaxRsBridgeConfiguration {

    @Bean
    public JaxRsHandlerMapping jaxRsHandlerMapping(ApplicationContext context) {
        return new JaxRsHandlerMapping(context);
    }

    @Bean
    public JaxRsHandlerAdapter jaxRsHandlerAdapter() {
        return new JaxRsHandlerAdapter();
    }
}
