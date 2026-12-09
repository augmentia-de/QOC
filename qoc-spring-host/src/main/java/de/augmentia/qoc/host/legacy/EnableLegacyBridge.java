package de.augmentia.qoc.host.legacy;

import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables the Strangler Fig bridge that runs the Quarkus host components as
 * Spring beans (see {@link LegacyComponentRegistrar}).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(LegacyComponentRegistrar.class)
public @interface EnableLegacyBridge {

    /** Base packages (comma separated) scanned for CDI components. */
    String basePackage() default "de.augmentia.oc.engine.http,de.augmentia.oc.engine.guardrail";
}
