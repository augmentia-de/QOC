package de.augmentia.qoc.workflowrunner.factory.gate;

import java.util.List;
import java.util.Map;

/**
 * Typed result of a factory gate.
 *
 * <p>{@code skipped} lists checks that were not executed (e.g. because no
 * command was configured). {@code requiredSkips} is the subset that the gate
 * treats as mandatory; a non-empty {@code requiredSkips} turns a would-be
 * {@link GateStatus#PASS} into {@link GateStatus#FAIL_SKIPPED_REQUIRED_CHECK}.</p>
 */
public record GateResult(
        String gate,
        GateStatus gateStatus,
        String failedStage,
        String workspace,
        String command,
        String testLevel,
        List<String> reportsFound,
        List<String> skipped,
        List<String> requiredSkips,
        List<String> diagnostics,
        Map<String, Object> metrics
) {
    public GateResult {
        reportsFound = reportsFound == null ? List.of() : List.copyOf(reportsFound);
        skipped = skipped == null ? List.of() : List.copyOf(skipped);
        requiredSkips = requiredSkips == null ? List.of() : List.copyOf(requiredSkips);
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
        gate = gate == null ? "" : gate;
        failedStage = failedStage == null ? "" : failedStage;
        workspace = workspace == null ? "" : workspace;
        command = command == null ? "" : command;
        testLevel = testLevel == null ? "UNIT" : testLevel;
    }

    public boolean passed() {
        return gateStatus == GateStatus.PASS;
    }

    /** True when a required check was skipped. */
    public boolean hasRequiredSkip() {
        return !requiredSkips.isEmpty();
    }
}
