package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.wiring.ExtensionPorts;
import de.augmentia.oc.engine.http.port.ExtensionPortContributor;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * Contributes the configured decision model (see
 * {@link Engine#decisionModelFromConfig()}) to the extension ports.
 */
@ApplicationScoped
@IfBuildProperty(name = "engine.decision.enabled", stringValue = "true", enableIfMissing = true)
public class DecisionPortContributor implements ExtensionPortContributor {

    @Override
    public void contribute(ExtensionPorts.Builder builder, Engine engine) {
        builder.decision(engine.decisionModelFromConfig());
    }

    @Override
    public boolean enabled(Engine engine) {
        return true; // always present (NoOp when disabled)
    }
}
