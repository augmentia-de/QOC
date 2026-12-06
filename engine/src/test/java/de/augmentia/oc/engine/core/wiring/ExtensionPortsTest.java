package de.augmentia.oc.engine.core.wiring;

import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProvenanceRecord;
import de.augmentia.oc.engine.core.model.SessionId;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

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

        defaults.provenance().append(SessionId.create(), new ProvenanceRecord(
                MessageId.create(), List.of(), List.of(), List.of(), Option.none(), "", Instant.now()));
        assertThat(defaults.provenance().bySession(SessionId.create(), 10)).isEmpty();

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
