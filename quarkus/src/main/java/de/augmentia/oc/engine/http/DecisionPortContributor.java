package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.wiring.ExtensionPorts;
import de.augmentia.oc.engine.http.port.ExtensionPortContributor;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
@IfBuildProperty(name = "engine.decision.enabled", stringValue = "true", enableIfMissing = true)
public class DecisionPortContributor implements ExtensionPortContributor {

    @Override
    public void contribute(ExtensionPorts.Builder builder, Engine engine) {
        if (!engine.decisionEnabled) {
            builder.decision(new de.augmentia.oc.engine.core.noop.NoOpDecisionModel());
            return;
        }
        builder.decision(new de.augmentia.oc.engine.runtime.provider.client.TypeSafeDecisionAdapter(
                engine.decisionBaseUrl, engine.decisionModel,
                engine.decisionApiKey.orElse(null), engine.decisionTimeoutSeconds, engine.decisionMaxRetries));
    }

    @Override
    public boolean enabled(Engine engine) {
        return true; // always present (NoOp when disabled)
    }
}