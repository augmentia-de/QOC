package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Principal;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.qoc.team.port.AgentDirectory;
import de.augmentia.qoc.team.port.AgentInfo;
import de.augmentia.qoc.team.port.NewAgent;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * {@link AgentDirectory} over the live {@link AgentCatalogue} and the agent
 * store. Tools, permissions and roles are clamped by
 * {@link AgentCapabilityPolicy}; persistence is an explicit flag.
 */
@ApplicationScoped
public class EngineAgentDirectory implements AgentDirectory {

    @Inject
    AgentCatalogue catalogue;

    @Inject
    jakarta.enterprise.inject.Instance<AgentStorePort> agentStore;

    @Inject
    Engine engine;

    @Inject
    AgentCapabilityPolicy capabilities;

    /** Creator of runtime-defined agents; survives only in this process. */
    private final java.util.Map<String, String> creators = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public Optional<AgentInfo> find(AgentId id) {
        String name = catalogue.nameOf(id);
        if (name == null) return Optional.empty();
        EngineConfig.AgentConfig config = catalogue.config(name);
        return Optional.of(new AgentInfo(id, name, "",
                config == null ? List.of() : config.toolAllow(), persistent(name),
                config == null ? "" : config.system()));
    }

    @Override
    public List<AgentInfo> list(ProjectId project) {
        List<AgentInfo> out = new ArrayList<>();
        for (AgentCatalogue.AgentDto agent : catalogue.list()) {
            if (agent.hidden()) continue;
            AgentId id;
            try {
                id = AgentId.parse(agent.id());
            } catch (IllegalArgumentException e) {
                continue;
            }
            EngineConfig.AgentConfig config = catalogue.config(agent.name());
            out.add(new AgentInfo(id, agent.name(), "",
                    config == null ? List.of() : config.toolAllow(), persistent(agent.name()),
                    config == null ? "" : config.system()));
        }
        return List.copyOf(out);
    }

    @Override
    public boolean mayUse(AgentId id, Principal principal, ProjectId project) {
        String name = catalogue.nameOf(id);
        if (name == null) return false;
        return catalogue.isAllowed(name, principal == null ? List.of() : principal.roles());
    }

    @Override
    public boolean mayCreateTeam(ProjectId project, Principal principal) {
        return capabilities.mayCreateTeam(project, principal);
    }

    @Override
    public boolean exists(ProjectId project, String name) {
        return name != null && catalogue.config(name) != null;
    }

    @Override
    public AgentId create(NewAgent spec, Principal principal) {
        Principal who = principal == null ? Principal.anonymous() : principal;
        List<String> tools = capabilities.clampTools(spec.allowedTools(), who);
        List<Rule> permissions = capabilities.clampPermissions(who);
        List<String> roles = capabilities.rolesFor(who);
        EngineConfig.AgentConfig cfg = new EngineConfig.AgentConfig(
                spec.name(), spec.persona(), false, "subagent", spec.model(), 0,
                tools, List.of(), permissions, List.of(), roles);
        catalogue.define(spec.name(), cfg, null);
        AgentId id = catalogue.resolve(spec.name());
        if (id != null) creators.put(id.value(), who.id());
        if (spec.persistent() && store() != null) {
            store().save(spec.name(), toWorkflowAgent(spec, id, tools, roles, permissions, who));
        }
        return id;
    }

    @Override
    public boolean update(AgentId id, String prompt, List<String> requestedTools, Principal principal) {
        if (id == null) return false;
        Principal who = principal == null ? Principal.anonymous() : principal;
        String name = catalogue.nameOf(id);
        if (name == null) return false;
        EngineConfig.AgentConfig current = catalogue.config(name);
        if (current == null) return false;
        boolean creator = who.id().equals(creators.get(id.value()));
        if (!creator && !capabilities.mayRemove(who)) return false;
        List<String> tools = capabilities.clampTools(requestedTools, who);
        String effectivePrompt = prompt == null ? current.system() : prompt;
        EngineConfig.AgentConfig updated = new EngineConfig.AgentConfig(
                name, effectivePrompt, current.hidden(), current.mode(), current.model(),
                current.maxSteps(), tools, current.toolDeny(), current.permissions(),
                current.mcpServers(), current.rolesAllowed(), current.verifyOnStop(),
                current.dataPolicyRules());
        catalogue.define(name, updated, catalogue.agentSkills(name));
        AgentStorePort store = store();
        if (store != null) {
            for (WorkflowDefinition.Agent stored : store.listAll()) {
                if (!stored.name().equalsIgnoreCase(name)) continue;
                store.save(stored.id(), new WorkflowDefinition.Agent(
                        stored.id(), stored.name(), stored.version(), stored.category(),
                        stored.model(), stored.temperature(), stored.maxTokens(), stored.topP(),
                        tools, stored.guardrailsInput(), stored.guardrailsOutput(), stored.hooks(),
                        stored.jsonOutput(), stored.active(), effectivePrompt,
                        stored.responseSchema(), stored.ownerId(), stored.rolesAllowed(),
                        stored.mode(), stored.skills(), stored.maxTurns(), stored.maxCost(),
                        stored.requiresHITL(), stored.permissions(), stored.dataPolicyRules()));
                break;
            }
        }
        return true;
    }

    @Override
    public boolean remove(AgentId id, Principal principal) {
        String name = catalogue.nameOf(id);
        if (name == null) return false;
        Principal who = principal == null ? Principal.anonymous() : principal;
        boolean creator = who.id().equals(creators.get(id.value()));
        AgentStorePort store = store();
        if (!creator && !capabilities.mayRemove(who)) {
            if (store != null) {
                for (WorkflowDefinition.Agent stored : store.listAll()) {
                    if (stored.name().equalsIgnoreCase(name) && who.id().equals(stored.ownerId())) {
                        creator = true;
                        break;
                    }
                }
            }
        }
        if (!creator && !capabilities.mayRemove(who)) return false;
        if (store != null) {
            for (WorkflowDefinition.Agent stored : store.listAll()) {
                if (stored.name().equalsIgnoreCase(name)) {
                    store.delete(stored.id());
                    break;
                }
            }
        }
        catalogue.remove(name);
        return true;
    }

    @Override
    public boolean hasNewWork(AgentId id, Instant since) {
        return since != null && engine.hasTurnsSince(id, since);
    }

    private boolean persistent(String name) {
        AgentStorePort store = store();
        if (store == null) return false;
        for (WorkflowDefinition.Agent stored : store.listAll()) {
            if (stored.name().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private AgentStorePort store() {
        return agentStore != null && agentStore.isResolvable() ? agentStore.get() : null;
    }

    private static WorkflowDefinition.Agent toWorkflowAgent(NewAgent spec, AgentId id, List<String> tools,
                                                            List<String> roles, List<Rule> permissions,
                                                            Principal owner) {
        return new WorkflowDefinition.Agent(
                spec.name(), spec.name(), "1.0.0", "team", spec.model(),
                0.3, 4096, 1.0,
                tools, List.of(), List.of(), List.of(),
                false, true, spec.persona(),
                null, owner.id(), roles, "subagent",
                (de.augmentia.oc.engine.runtime.skill.AgentSkillPolicy) null, 0, 0.0, false,
                permissions, "");
    }
}
