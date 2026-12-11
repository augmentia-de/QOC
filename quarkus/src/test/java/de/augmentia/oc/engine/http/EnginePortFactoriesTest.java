package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.contract.permission.DataPolicy;
import de.augmentia.oc.engine.core.noop.NoOpDataPolicy;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EnginePortFactoriesTest {

    private static EnginePortFactories.MemorySettings memorySettings(boolean enabled,
                                                                     String backend,
                                                                     boolean memoryMode) {
        return new EnginePortFactories.MemorySettings(
                enabled, backend, memoryMode, "retire-on-conflict", "", 0, -1);
    }

    @Test
    void memoryStoreIsNullWhenDisabled() {
        assertThat(EnginePortFactories.memoryStore(
                memorySettings(false, "auto", true), null, null)).isNull();
    }

    @Test
    void memoryStoreFallsBackToInMemoryWithoutDataSource() {
        MemoryStore store = EnginePortFactories.memoryStore(
                memorySettings(true, "sql", false), null, null);

        assertThat(store)
                .isInstanceOf(de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore.class);
    }

    @Test
    void memoryStoreUsesInMemoryBackendInMemoryMode() {
        MemoryStore store = EnginePortFactories.memoryStore(
                memorySettings(true, "auto", true), null, null);

        assertThat(store)
                .isInstanceOf(de.augmentia.oc.engine.adapter.memory.InMemoryMemoryStore.class);
    }

    @Test
    void provenanceStoreIsNullWhenDisabled() {
        assertThat(EnginePortFactories.provenanceStore(false, "auto", true, null)).isNull();
        assertThat(EnginePortFactories.provenanceStore(false, "auto", false, null)).isNull();
    }

    @Test
    void dataPolicyIsNullWhenDisabled() {
        assertThat(EnginePortFactories.dataPolicy(false, "/does/not/matter.yaml")).isNull();
    }

    @Test
    void decisionModelIsNoOpWhenDisabled() {
        assertThat(EnginePortFactories.decisionModel(
                false, "https://example.invalid", "m", null, 1, 0))
                .isInstanceOf(de.augmentia.oc.engine.core.noop.NoOpDecisionModel.class);
    }

    @Test
    void decisionModelIsTypeSafeAdapterWhenEnabled() {
        assertThat(EnginePortFactories.decisionModel(
                true, "https://example.invalid", "m", "key", 1, 0))
                .isInstanceOf(de.augmentia.oc.engine.runtime.provider.client.TypeSafeDecisionAdapter.class);
    }

    @Test
    void dataPolicyFallsBackToNoOpWithoutRules() {
        DataPolicy policy = EnginePortFactories.dataPolicy(true, "");

        assertThat(policy).isSameAs(NoOpDataPolicy.INSTANCE);
    }

    @Test
    void dataPolicyReturnsEmptyRulesForMissingFile() {
        DataPolicy policy = EnginePortFactories.dataPolicy(
                true, "/definitely/not/a/real/policy.yaml");

        assertThat(policy)
                .isInstanceOf(de.augmentia.oc.engine.core.eval.DataPolicyRules.class);
    }
}
