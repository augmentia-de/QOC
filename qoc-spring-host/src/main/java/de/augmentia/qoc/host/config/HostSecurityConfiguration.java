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
    public de.augmentia.qoc.host.legacy.CapabilityRateLimitServletFilter capabilityRateLimitServletFilter(
            @Value("${engine.http.capability-rate-limit-per-minute:120}") int limitPerMinute) {
        return new de.augmentia.qoc.host.legacy.CapabilityRateLimitServletFilter(limitPerMinute);
    }

    @Bean
    public de.augmentia.qoc.host.legacy.OidcPrincipalBridgeFilter oidcPrincipalBridgeFilter(
            de.augmentia.oc.engine.http.security.PrincipalContext principalContext) {
        return new de.augmentia.qoc.host.legacy.OidcPrincipalBridgeFilter(principalContext);
    }

    /**
     * The Spring Security chain: every request is permitted at the servlet
     * level; the legacy filters decide about authentication (local, Basic,
     * OIDC). A JWT decoder is only created when an issuer is configured.
     */
    @Bean
    public org.springframework.security.web.SecurityFilterChain securityFilterChain(
            org.springframework.security.config.annotation.web.builders.HttpSecurity http,
            org.springframework.beans.factory.ObjectProvider<org.springframework.security.oauth2.jwt.JwtDecoder> decoder)
            throws Exception {
        http.csrf(org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
        org.springframework.security.oauth2.jwt.JwtDecoder jwtDecoder = decoder.getIfAvailable();
        if (jwtDecoder != null) {
            http.oauth2ResourceServer(resourceServer ->
                    resourceServer.jwt(jwt -> jwt.decoder(jwtDecoder)));
        }
        return http.build();
    }

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "qoc.security.oidc.issuer-uri")
    public org.springframework.security.oauth2.jwt.JwtDecoder jwtDecoder(
            @Value("${qoc.security.oidc.issuer-uri}") String issuer) {
        return org.springframework.security.oauth2.jwt.JwtDecoders.fromIssuerLocation(issuer);
    }

    @Bean
    public SecuritySettings securitySettings(
            @Value("${engine.security.mode:}") String mode,
            @Value("${engine.security.trusted-proxies:}") String trustedProxies,
            @Value("${engine.auth.password:}") String password) {
        return new SecuritySettings(mode, trustedProxies, password);
    }
}
