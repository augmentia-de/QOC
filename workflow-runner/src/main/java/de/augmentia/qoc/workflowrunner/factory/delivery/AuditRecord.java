package de.augmentia.qoc.workflowrunner.factory.delivery;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record AuditRecord(
        String auditId,
        String runId,
        String workflowId,
        List<String> commitShas,
        List<String> recipeVersions,
        List<String> promptVersions,
        List<String> toolCalls,
        List<Map<String, Object>> gateResults,
        String riskTier,
        Instant timestamp
) {
    public AuditRecord {
        if (auditId == null) auditId = "";
        if (runId == null) runId = "";
        if (workflowId == null) workflowId = "";
        commitShas = commitShas == null ? List.of() : List.copyOf(commitShas);
        recipeVersions = recipeVersions == null ? List.of() : List.copyOf(recipeVersions);
        promptVersions = promptVersions == null ? List.of() : List.copyOf(promptVersions);
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        gateResults = gateResults == null ? List.of() : List.copyOf(gateResults);
        if (riskTier == null) riskTier = "";
        if (timestamp == null) timestamp = Instant.now();
    }
}

