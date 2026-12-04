package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.spi.WorkflowAgentProvider;
import de.augmentia.oc.engine.http.spi.WorkflowAgentView;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-app bridge from the workflow agent store into the neutral
 * {@link WorkflowAgentProvider} used by core chat/session code.
 *
 * <p>This bean is excluded from engine-only builds because it imports the
 * workflow runner.</p>
 */
@ApplicationScoped
public class WorkflowAgentProviderBean implements WorkflowAgentProvider {

    @Inject
    AgentStorePort store;

    @Override
    public WorkflowAgentView find(String idOrName) {
        if (idOrName == null || idOrName.isBlank() || store == null) return null;
        WorkflowDefinition.Agent direct = store.get(idOrName);
        if (direct != null) return toView(direct);
        for (WorkflowDefinition.Agent candidate : safeList()) {
            if (candidate != null && (idOrName.equalsIgnoreCase(candidate.id())
                    || idOrName.equalsIgnoreCase(candidate.name()))) {
                return toView(candidate);
            }
        }
        return null;
    }

    @Override
    public List<WorkflowAgentView> list() {
        List<WorkflowAgentView> result = new ArrayList<>();
        for (WorkflowDefinition.Agent agent : safeList()) {
            if (agent != null) result.add(toView(agent));
        }
        return List.copyOf(result);
    }

    private List<WorkflowDefinition.Agent> safeList() {
        if (store == null) return List.of();
        List<WorkflowDefinition.Agent> agents = store.listAll();
        return agents == null ? List.of() : agents;
    }

    private WorkflowAgentView toView(WorkflowDefinition.Agent agent) {
        return new WorkflowAgentView(
                agent.id(),
                agent.name(),
                agent.version(),
                agent.category(),
                agent.model(),
                agent.temperature(),
                agent.maxTokens(),
                agent.topP(),
                agent.tools(),
                agent.guardrailsInput(),
                agent.guardrailsOutput(),
                agent.hooks(),
                agent.jsonOutput(),
                agent.active(),
                agent.systemPrompt(),
                agent.responseSchema(),
                agent.ownerId(),
                agent.rolesAllowed(),
                agent.mode(),
                agent.skills(),
                agent.maxTurns(),
                agent.maxCost(),
                agent.requiresHITL(),
                agent.permissions(),
                agent.dataPolicyRules());
    }
}
