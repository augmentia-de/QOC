package de.augmentia.qoc.workflowrunner.generate;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.registry.NodeTypeCatalog;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import de.augmentia.qoc.workflowrunner.validation.GraphSemanticsValidator;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic part of workflow generation.
 *
 * <p>Parses a planner reply, builds the definition, validates structure and
 * semantics, and returns structured errors/warnings. It never calls an LLM and
 * never persists anything. The LLM-facing orchestration lives in the workflow
 * nodes and in {@link WorkflowGenerator}.</p>
 */
public final class WorkflowPlanCompiler {

    public enum Status { VALID, INVALID }

    public record BuildResult(Status status,
                              WorkflowDefinition workflow,
                              List<String> errors,
                              List<String> warnings) {

        public BuildResult {
            errors = errors == null ? List.of() : List.copyOf(errors);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }

        public boolean valid() {
            return status == Status.VALID;
        }

        public static BuildResult invalid(List<String> errors) {
            return new BuildResult(Status.INVALID, null, errors, List.of());
        }
    }

    private final ObjectMapper mapper;
    private final NodeTypeCatalog catalog;

    public WorkflowPlanCompiler(ObjectMapper mapper) {
        this(mapper, null);
    }

    /**
     * @param catalog optional host catalog; {@code null} validates against the
     *                built-in node types only
     */
    public WorkflowPlanCompiler(ObjectMapper mapper, NodeTypeCatalog catalog) {
        if (mapper == null) throw new IllegalArgumentException("mapper must not be null");
        this.mapper = mapper;
        this.catalog = catalog;
    }

    public BuildResult compile(String rawPlan, String workflowId) {
        return compile(rawPlan, workflowId, 0);
    }

    /**
     * @param maxSteps maximum number of planner steps; {@code 0} means no limit
     */
    public BuildResult compile(String rawPlan, String workflowId, int maxSteps) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        String json;
        try {
            json = StripFences.strip(rawPlan);
        } catch (RuntimeException e) {
            return BuildResult.invalid(List.of("cannot strip planner reply: " + e.getMessage()));
        }
        if (json == null || json.isBlank()) {
            return BuildResult.invalid(List.of("planner reply is empty"));
        }

        WorkflowPlanParser.WorkbookResult parsed;
        try {
            parsed = WorkflowPlanParser.parseSteps(mapper, json);
        } catch (IllegalArgumentException e) {
            return BuildResult.invalid(List.of(e.getMessage() == null ? "invalid planner JSON" : e.getMessage()));
        }

        if (maxSteps > 0 && parsed.steps() != null && parsed.steps().size() > maxSteps) {
            return BuildResult.invalid(List.of(
                    "plan exceeds max steps: " + parsed.steps().size() + " > " + maxSteps));
        }

        WorkflowDefinition def;
        try {
            def = WorkflowBuilder.build(parsed, workflowId);
        } catch (RuntimeException e) {
            return BuildResult.invalid(List.of(
                    e.getMessage() == null ? "cannot build workflow" : e.getMessage()));
        }

        try {
            GraphCompiler.ValidationResult structural = GraphCompiler.validate(def, catalog);
            if (!structural.valid()) errors.addAll(structural.errors());
        } catch (RuntimeException e) {
            errors.add("structural validation failed: " + e.getMessage());
        }

        try {
            List<String> semanticFindings = GraphSemanticsValidator.validate(
                    def, catalog == null ? null : catalog.registry());
            for (String finding : semanticFindings) {
                if (finding == null || finding.isBlank()) continue;
                if (finding.startsWith("WARN:")) {
                    warnings.add(finding.substring("WARN:".length()).trim());
                } else {
                    errors.add(finding);
                }
            }
        } catch (RuntimeException e) {
            errors.add("semantic validation failed: " + e.getMessage());
        }

        try {
            warnings.addAll(WorkflowContractValidator.validate(def));
        } catch (RuntimeException e) {
            warnings.add("contract validation failed: " + e.getMessage());
        }

        Status status = errors.isEmpty() ? Status.VALID : Status.INVALID;
        return new BuildResult(status, def, errors, warnings);
    }
}
