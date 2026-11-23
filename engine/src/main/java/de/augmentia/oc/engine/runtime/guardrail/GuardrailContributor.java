package de.augmentia.oc.engine.runtime.guardrail;

/**
 * SPI for guardrail families.
 *
 * <p>Implementations are discovered via {@link java.util.ServiceLoader} when a
 * {@link GuardrailRegistry} is created. The core engine therefore carries no
 * compile-time reference to any concrete built-in guardrail; addon jars
 * provide the implementations through
 * {@code META-INF/services/de.augmentia.oc.engine.runtime.guardrail.GuardrailContributor}.</p>
 */
public interface GuardrailContributor {

    /** Whether this contributor should be applied in the current build. */
    default boolean enabled() { return true; }

    /** Registers all guardrails of this contributor into the given registry. */
    void register(GuardrailRegistry registry);
}
