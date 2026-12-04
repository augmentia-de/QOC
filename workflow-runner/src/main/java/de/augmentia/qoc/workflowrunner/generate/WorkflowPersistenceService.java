package de.augmentia.qoc.workflowrunner.generate;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persists generated workflows and (optionally) their agents.
 *
 * <p>This is deliberately separate from {@link WorkflowPlanCompiler}: callers
 * must validate first, then persist. Generated agents receive globally unique
 * IDs and the node {@code agentRef}s are rewritten to those IDs. Without an
 * {@link AgentStorePort}, the workflow keeps its inline agents.</p>
 */
public final class WorkflowPersistenceService {

    private final WorkflowDefinitionStore store;
    private final AgentStorePort agentStore;

    public WorkflowPersistenceService(WorkflowDefinitionStore store, AgentStorePort agentStore) {
        if (store == null) throw new IllegalArgumentException("store must not be null");
        this.store = store;
        this.agentStore = agentStore;
    }

    public WorkflowDefinition persist(WorkflowDefinition def) {
        if (def == null) throw new IllegalArgumentException("definition must not be null");

        WorkflowDefinition persisted = def;
        if (agentStore != null && def.agents() != null && !def.agents().isEmpty()) {
            String wfId = def.id();
            Map<String, String> idMap = new LinkedHashMap<>();
            List<WorkflowDefinition.Agent> newAgents = new ArrayList<>();
            for (WorkflowDefinition.Agent a : def.agents()) {
                String newId = "gen-" + wfId + "-" + a.id();
                int suffix = 2;
                String candidate = newId;
                while (agentStore.get(candidate) != null) {
                    candidate = newId + "-" + suffix++;
                }
                newId = candidate;
                WorkflowDefinition.Agent stored = new WorkflowDefinition.Agent(
                        newId,
                        a.name().isBlank() ? a.id() : a.name(),
                        a.version(),
                        "Generated",
                        a.model(),
                        a.temperature(),
                        a.maxTokens(),
                        a.topP(),
                        a.tools(),
                        a.guardrailsInput(),
                        a.guardrailsOutput(),
                        a.hooks(),
                        a.jsonOutput(),
                        a.active(),
                        a.systemPrompt(),
                        a.responseSchema(),
                        a.ownerId(),
                        a.rolesAllowed(),
                        a.mode(),
                        a.skills(),
                        a.maxTurns(),
                        a.maxCost(),
                        a.requiresHITL(),
                        a.permissions() == null ? List.of() : a.permissions(),
                        a.dataPolicyRules() == null ? "" : a.dataPolicyRules());
                agentStore.save(newId, stored);
                idMap.put(a.id(), newId);
                newAgents.add(stored);
            }

            List<WorkflowDefinition.Node> newNodes = new ArrayList<>();
            for (WorkflowDefinition.Node n : def.nodes()) {
                if (n.data() != null && n.data().agentRef() != null
                        && idMap.containsKey(n.data().agentRef())) {
                    WorkflowDefinition.NodeData d = n.data();
                    WorkflowDefinition.NodeData nd = new WorkflowDefinition.NodeData(
                            d.title(), idMap.get(d.agentRef()), d.requiresHumanApproval(),
                            d.assignee(), d.maxIterations(), d.exitCondition(), d.bodySteps(),
                            d.joinType(), d.joinN(), d.branches(), d.defaultTarget(),
                            d.workflowRef(), d.responseSchema(), d.mcpServer(), d.mcpTool(),
                            d.args(), d.jsonOutput(), d.outputContract(), d.contextRefs(),
                            d.strict(), d.verifyOnStop());
                    newNodes.add(new WorkflowDefinition.Node(n.id(), n.type(), n.position(), nd));
                } else {
                    newNodes.add(n);
                }
            }
            persisted = new WorkflowDefinition(def.id(), def.name(), def.version(), def.status(),
                    newNodes, def.edges(), newAgents, def.ownerId(), def.systemPrompt(), def.inputSchema());
        }

        String id = persisted.id();
        if (id == null || id.isBlank()) {
            id = "wf-" + UUID.randomUUID().toString().substring(0, 8);
            persisted = new WorkflowDefinition(id, persisted.name(), persisted.version(), persisted.status(),
                    persisted.nodes(), persisted.edges(), persisted.agents(), persisted.ownerId(),
                    persisted.systemPrompt(), persisted.inputSchema());
        }
        return store.save(id, persisted);
    }
}
