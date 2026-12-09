package de.augmentia.qoc.host.legacy;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyScanTest {

    @Test
    void scansTheLegacyComponents() {
        List<Class<?>> types = LegacyComponentRegistrar.scan("de.augmentia.oc.engine.http");
        assertThat(types).extracting(Class::getSimpleName)
                .contains("Engine", "AgentCatalogue", "EngineConfig", "PrincipalContext", "AdminResource");
    }
}
