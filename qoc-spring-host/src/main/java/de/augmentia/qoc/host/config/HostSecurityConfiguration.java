package de.augmentia.qoc.host.config;

import de.augmentia.qoc.host.security.PrincipalContext;
import de.augmentia.qoc.host.security.SecuritySettings;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Security settings and the request principal for the Spring host. */
@Configuration(proxyBeanMethods = false)
public class HostSecurityConfiguration {

    @Bean
    public PrincipalContext hostPrincipalContext() {
        return new PrincipalContext();
    }

    @Bean
    public SecuritySettings securitySettings(
            @Value("${engine.security.mode:}") String mode,
            @Value("${engine.security.trusted-proxies:}") String trustedProxies,
            @Value("${engine.password:}") String password) {
        return new SecuritySettings(mode, trustedProxies, password);
    }
}
