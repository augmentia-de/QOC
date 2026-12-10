package de.augmentia.qoc.host.legacy;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;
import io.vertx.core.Vertx;
import org.eclipse.microprofile.config.Config;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Strangler Fig S1: infrastructure the legacy Quarkus components expect,
 * provided by the Spring host while the Quarkus host keeps running.
 */
@Configuration(proxyBeanMethods = false)
@EnableLegacyBridge
public class LegacyBridgeConfiguration {

    @Bean
    public Config microProfileConfig(Environment environment) {
        return new EnvironmentConfig(environment);
    }

    @Bean
    public MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    @Bean
    public Tracer tracer() {
        return OpenTelemetry.noop().getTracer("qoc");
    }

    @Bean(destroyMethod = "close")
    public Vertx vertx() {
        return Vertx.vertx();
    }

    @Bean
    public static LegacyPrincipalInitializer legacyPrincipalInitializer(
            de.augmentia.qoc.host.security.SecuritySettings settings) {
        return new LegacyPrincipalInitializer(settings);
    }

    @Bean
    public TrustedProxyServletFilter trustedProxyServletFilter(
            de.augmentia.oc.engine.http.security.SecurityConfig legacySecurityConfig,
            de.augmentia.oc.engine.http.security.PrincipalContext legacyPrincipalContext) {
        return new TrustedProxyServletFilter(legacySecurityConfig, legacyPrincipalContext);
    }

    @Bean
    public LegacySecurityFilter legacySecurityFilter(
            de.augmentia.oc.engine.http.security.PrincipalContext legacyPrincipalContext,
            de.augmentia.qoc.host.security.SecuritySettings settings,
            @org.springframework.beans.factory.annotation.Value("${engine.auth.password:}") String password,
            @org.springframework.beans.factory.annotation.Value("${engine.system.token:disabled}") String systemToken,
            @org.springframework.beans.factory.annotation.Value("${engine.system.roles:system}") String systemRoles) {
        return new LegacySecurityFilter(legacyPrincipalContext, settings, password, systemToken, systemRoles);
    }

    @Bean
    @org.springframework.context.annotation.Primary
    public com.fasterxml.jackson.databind.ObjectMapper legacyObjectMapper() {
        com.fasterxml.jackson.databind.ObjectMapper mapper =
                new com.fasterxml.jackson.databind.ObjectMapper();
        mapper.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        mapper.disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        return mapper;
    }

    /**
     * The legacy domain types use Jackson 2 annotations and custom
     * deserializers (for example {@code AgentSkillPolicyDeserializer}), which
     * Jackson 3 ignores. JSON therefore goes through a Jackson 2 converter
     * first, so legacy request bodies keep working.
     */
    @Bean
    public org.springframework.web.servlet.config.annotation.WebMvcConfigurer legacyJsonConverter(
            com.fasterxml.jackson.databind.ObjectMapper legacyObjectMapper) {
        return new org.springframework.web.servlet.config.annotation.WebMvcConfigurer() {
            @Override
            public void extendMessageConverters(
                    java.util.List<org.springframework.http.converter.HttpMessageConverter<?>> converters) {
                converters.add(0, new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(
                        legacyObjectMapper));
            }
        };
    }


    @Bean
    public LegacyJsonConverterNormalizer legacyJsonConverterNormalizer(
            com.fasterxml.jackson.databind.ObjectMapper legacyObjectMapper) {
        return new LegacyJsonConverterNormalizer(legacyObjectMapper);
    }

    /**
     * Placeholder for the LangChain4j model injected by the legacy provider
     * producer. The Spring provider path never calls it; it exists so the CDI
     * graph can be satisfied during the transition.
     */
    @Bean
    public dev.langchain4j.model.chat.ChatModel langChain4jChatModel() {
        return new dev.langchain4j.model.chat.ChatModel() {
        };
    }

    @Bean
    public dev.langchain4j.model.chat.StreamingChatModel langChain4jStreamingChatModel() {
        return new dev.langchain4j.model.chat.StreamingChatModel() {
        };
    }

    @Bean
    public io.vertx.mutiny.core.eventbus.EventBus vertxEventBus(Vertx vertx) {
        return new io.vertx.mutiny.core.eventbus.EventBus(vertx.eventBus());
    }

}
