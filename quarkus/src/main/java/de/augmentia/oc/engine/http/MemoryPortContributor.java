package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.wiring.ExtensionPorts;
import de.augmentia.oc.engine.http.port.ExtensionPortContributor;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
@IfBuildProperty(name = "engine.memory.enabled", stringValue = "true")
public class MemoryPortContributor implements ExtensionPortContributor {

    @Override
    public void contribute(ExtensionPorts.Builder builder, Engine engine) {
        builder.memory(engine.createMemoryStore());
    }

    @Override
    public boolean enabled(Engine engine) {
        return engine.memoryEnabled;
    }
}