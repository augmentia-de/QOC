package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.wiring.ExtensionPorts;
import de.augmentia.oc.engine.http.port.ExtensionPortContributor;


import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class ProvenancePortContributor implements ExtensionPortContributor {

    @Override
    public void contribute(ExtensionPorts.Builder builder, Engine engine) {
        builder.provenance(engine.createProvenanceStore());
    }

    @Override
    public boolean enabled(Engine engine) {
        return engine.provenanceEnabled;
    }
}