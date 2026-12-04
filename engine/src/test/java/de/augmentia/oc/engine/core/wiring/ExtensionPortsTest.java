package de.augmentia.oc.engine.core.wiring;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExtensionPortsTest {

    @Test
    void defaultsAndBuilderUseNoOpFallbacks() {
        ExtensionPorts defaults = ExtensionPorts.defaults();
        assertThat(defaults.provenance()).isNotNull();
        assertThat(defaults.memory()).isNotNull();
        assertThat(defaults.decision()).isNotNull();
        assertThat(defaults.dataPolicy()).isNotNull();
        assertThat(defaults.agentAuthoring()).isNotNull();

        ExtensionPorts built = new ExtensionPorts.Builder()
                .provenance(null).memory(null).decision(null)
                .dataPolicy(null).agentAuthoring(null).build();
        assertThat(built.provenance()).isNotNull();
        assertThat(built.memory()).isNotNull();
        assertThat(built.decision()).isNotNull();
        assertThat(built.dataPolicy()).isNotNull();
        assertThat(built.agentAuthoring()).isNotNull();
    }
}
