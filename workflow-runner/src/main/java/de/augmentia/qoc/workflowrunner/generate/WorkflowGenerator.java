package de.augmentia.qoc.workflowrunner.generate;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import de.augmentia.qoc.workflowrunner.store.WorkflowDefinitionStore;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Orchestrates workflow generation from a free-text prompt:
 *   prompt -> LLM -> deterministic compiler -> persist.
 *
 * <p>The deterministic parsing/building/validation lives in
 * {@link WorkflowPlanCompiler}; agent persistence lives in
 * {@link WorkflowPersistenceService}. This class keeps the historic
 * synchronous API for callers that do not use the workflow path.</p>
 */
public class WorkflowGenerator {

    private static final String SYSTEM_PROMPT = """
            You are a workflow architect. Create a workflow as JSON with this schema:
            {
              "workflowName": "short name",
              "description": "one sentence",
              "steps": [
                {
                  "agentRole": "analyzer",
                  "instruction": "what this step does",
                  "tools": ["read", "grep"],
                  "dependsOn": [],
                  "timeoutSeconds": 120,
                  "systemPrompt": "optional system prompt for the agent"
                }
              ]
            }
            Rules:
            - Each step's agentRole must be unique.
            - dependsOn may only reference existing agentRoles.
            - No cycles in the dependency graph.
            - Keep the plan at 10 steps or fewer.
            - Respond with ONLY the JSON object, no markdown, no prose.
            """;

    private final Function<String, String> llmCaller;
    private final WorkflowPlanCompiler compiler;
    private final WorkflowPersistenceService persistence;

    public WorkflowGenerator(Function<String, String> llmCaller,
                            WorkflowDefinitionStore store,
                            com.fasterxml.jackson.databind.ObjectMapper mapper) {
        this(llmCaller, store, null, mapper);
    }

    public WorkflowGenerator(Function<String, String> llmCaller,
                            WorkflowDefinitionStore store,
                            AgentStorePort agentStore,
                            com.fasterxml.jackson.databind.ObjectMapper mapper) {
        if (llmCaller == null || store == null || mapper == null) {
            throw new IllegalArgumentException("dependencies must not be null");
        }
        this.llmCaller = llmCaller;
        this.compiler = new WorkflowPlanCompiler(mapper);
        this.persistence = new WorkflowPersistenceService(store, agentStore);
    }

    public WorkflowDefinition generate(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("prompt must not be blank");
        }
        String fullPrompt = SYSTEM_PROMPT + "\n\nUser request: " + prompt.trim();
        String raw = llmCaller.apply(fullPrompt);

        WorkflowPlanCompiler.BuildResult result = compiler.compile(raw, null, GenerateConfig.maxSteps());
        if (!result.valid()) {
            throw new IllegalArgumentException("Generated workflow invalid: " + result.errors());
        }

        WorkflowDefinition def = persistence.persist(result.workflow());

        List<String> contractWarnings = new ArrayList<>(result.warnings());
        contractWarnings.addAll(WorkflowContractValidator.validateWithLlm(def, llmCaller));
        if (!contractWarnings.isEmpty()) {
            System.getLogger(WorkflowGenerator.class.getName())
                    .log(System.Logger.Level.WARNING,
                            "Generated workflow contract warnings: " + contractWarnings);
        }
        return def;
    }
}
