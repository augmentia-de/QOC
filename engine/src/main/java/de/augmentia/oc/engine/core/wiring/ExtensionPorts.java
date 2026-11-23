package de.augmentia.oc.engine.core.wiring;

import de.augmentia.oc.engine.core.contract.permission.DataPolicy;
import de.augmentia.oc.engine.core.noop.NoOpAgentAuthoring;
import de.augmentia.oc.engine.core.noop.NoOpDataPolicy;
import de.augmentia.oc.engine.core.noop.NoOpDecisionModel;
import de.augmentia.oc.engine.core.noop.NoOpMemoryStore;
import de.augmentia.oc.engine.core.noop.NoOpProvenanceStore;
import de.augmentia.oc.engine.core.port.runtime.AgentAuthoringPort;
import de.augmentia.oc.engine.core.port.runtime.DecisionModel;
import de.augmentia.oc.engine.core.port.store.MemoryStore;
import de.augmentia.oc.engine.core.port.store.ProvenanceStore;

/**
 * Optional extension ports (provenance, memory, decision model, data policy).
 * All default to no-op, so the engine works without any extension enabled.
 */
public record ExtensionPorts(
        ProvenanceStore provenance,
        MemoryStore memory,
        DecisionModel decision,
        DataPolicy dataPolicy,
        AgentAuthoringPort agentAuthoring) {

    public ExtensionPorts {
        if (provenance == null) provenance = NoOpProvenanceStore.INSTANCE;
        if (memory == null) memory = NoOpMemoryStore.INSTANCE;
        if (decision == null) decision = new NoOpDecisionModel();
        if (dataPolicy == null) dataPolicy = NoOpDataPolicy.INSTANCE;
        if (agentAuthoring == null) agentAuthoring = NoOpAgentAuthoring.INSTANCE;
    }

    /** Backward-compatible constructor without agent authoring. */
    public ExtensionPorts(ProvenanceStore provenance, MemoryStore memory,
                          DecisionModel decision, DataPolicy dataPolicy) {
        this(provenance, memory, decision, dataPolicy, null);
    }

    public static ExtensionPorts defaults() {
        return new ExtensionPorts(null, null, null, null, null);
    }

    /** Mutable builder for ExtensionPortContributor implementations. */
    public static final class Builder {
        private ProvenanceStore provenance = NoOpProvenanceStore.INSTANCE;
        private MemoryStore memory = NoOpMemoryStore.INSTANCE;
        private DecisionModel decision = new NoOpDecisionModel();
        private DataPolicy dataPolicy = NoOpDataPolicy.INSTANCE;
        private AgentAuthoringPort agentAuthoring = NoOpAgentAuthoring.INSTANCE;

        public Builder provenance(ProvenanceStore store) {
            this.provenance = (store == null) ? NoOpProvenanceStore.INSTANCE : store;
            return this;
        }

        public Builder memory(MemoryStore store) {
            this.memory = (store == null) ? NoOpMemoryStore.INSTANCE : store;
            return this;
        }

        public Builder decision(DecisionModel model) {
            this.decision = (model == null) ? new NoOpDecisionModel() : model;
            return this;
        }

        public Builder dataPolicy(DataPolicy policy) {
            this.dataPolicy = (policy == null) ? NoOpDataPolicy.INSTANCE : policy;
            return this;
        }

        public Builder agentAuthoring(AgentAuthoringPort port) {
            this.agentAuthoring = (port == null) ? NoOpAgentAuthoring.INSTANCE : port;
            return this;
        }

        public ExtensionPorts build() {
            return new ExtensionPorts(provenance, memory, decision, dataPolicy, agentAuthoring);
        }
    }
}
