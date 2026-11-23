package de.augmentia.oc.engine.http.port;

import de.augmentia.oc.engine.core.wiring.ExtensionPorts;

/**
 * Quarkus-side extension-port contributor. Implementations are CDI beans and
 * may be gated with {@code @IfBuildProperty} for build-time selection.
 */
public interface ExtensionPortContributor {

    void contribute(ExtensionPorts.Builder builder, de.augmentia.oc.engine.http.Engine engine);

    default boolean enabled(de.augmentia.oc.engine.http.Engine engine) {
        return true;
    }
}
