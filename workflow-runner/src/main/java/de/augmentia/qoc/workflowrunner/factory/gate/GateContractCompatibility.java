package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.model.ErrorCode;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GateContractCompatibility implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "gate_contract_compatibility";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        try {
            Path workspace = GateOptions.workspace(opts);
            workspace = GateCommandResolver.resolveWorkspace(workspace, opts);

            // OpenAPI diff.
            String openapiCommand = GateOptions.string(opts, "openapi_diff_command", "openapiDiffCommand");
            String openapiBaseline = GateOptions.string(opts, "openapi_baseline", "openapiBaseline");
            String openapiCurrent = GateOptions.string(opts, "openapi_current", "openapiCurrent");
            if (openapiCommand.isBlank() && !openapiBaseline.isBlank() && !openapiCurrent.isBlank()) {
                Path b = GateOptions.resolve(workspace, openapiBaseline);
                Path c = GateOptions.resolve(workspace, openapiCurrent);
                if (b != null && c != null && Files.isRegularFile(b) && Files.isRegularFile(c)) {
                    openapiCommand = "openapi-diff " + b + " " + c;
                }
            }
            metrics.put("openapi_command", openapiCommand);
            if (!openapiCommand.isBlank()) {
                ProcessRunner.Result r = ProcessRunner.run(workspace, openapiCommand, GateOptions.intValue(opts, "openapi_timeout_seconds", 300));
                metrics.put("openapi_exit_code", r.exitCode());
                metrics.put("openapi_output_tail", GateOptions.tail(r.output(), 2000));
                if (r.timedOut()) {
                    diagnostics.add("openapi-diff timed out");
                    return fail(node, ctx, gate, diagnostics, metrics);
                }
                if (r.exitCode() == 127 || (r.output() != null && r.output().toLowerCase().contains("not found"))) {
                    diagnostics.add("openapi-diff not installed; skipped");
                } else if (r.exitCode() != 0) {
                    diagnostics.add("breaking contract change detected (openapi-diff exit " + r.exitCode() + ")");
                    return fail(node, ctx, gate, diagnostics, metrics);
                }
            } else {
                diagnostics.add("openapi-diff skipped (no baseline/current or command)");
            }

            // Protobuf buf breaking.
            String bufCommand = GateOptions.string(opts, "buf_command", "bufCommand", "buf_breaking_command");
            if (!bufCommand.isBlank()) {
                ProcessRunner.Result r = ProcessRunner.run(workspace, bufCommand, GateOptions.intValue(opts, "buf_timeout_seconds", 300));
                metrics.put("buf_exit_code", r.exitCode());
                metrics.put("buf_output_tail", GateOptions.tail(r.output(), 2000));
                if (r.exitCode() == 127 || (r.output() != null && r.output().toLowerCase().contains("not found"))) {
                    diagnostics.add("buf not installed; skipped");
                } else if (r.timedOut() || r.exitCode() != 0) {
                    diagnostics.add("breaking protobuf change detected (buf exit " + r.exitCode() + ")");
                    return fail(node, ctx, gate, diagnostics, metrics);
                }
            } else {
                diagnostics.add("buf breaking check skipped (no command configured)");
            }

            // Jackson roundtrip tests.
            List<String> roundtripFiles = GateOptions.stringList(opts, "roundtrip_files", "roundtripFiles", "jackson_roundtrip_files");
            if (roundtripFiles.isEmpty()) {
                Object v = GateOptions.opt(opts, "roundtrip_file", "roundtripFile");
                if (v != null) roundtripFiles = List.of(String.valueOf(v));
            }
            int checked = 0;
            for (String rf : roundtripFiles) {
                Path file = GateOptions.resolve(workspace, rf);
                if (file == null || !Files.isRegularFile(file)) {
                    diagnostics.add("roundtrip file not found: " + rf);
                    return fail(node, ctx, gate, diagnostics, metrics);
                }
                String json = Files.readString(file);
                Object first = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(json, Object.class);
                String serialized = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().writeValueAsString(first);
                Object second = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(serialized, Object.class);
                checked++;
                if (!first.equals(second)) {
                    diagnostics.add("jackson roundtrip mismatch: " + rf);
                    return fail(node, ctx, gate, diagnostics, metrics);
                }
            }
            metrics.put("roundtrip_files_checked", checked);

            return GateSupport.pass(node, ctx, gate, GateSupport.structured(gate, GateStatus.PASS, "", diagnostics, metrics));
        } catch (RuntimeException e) {
            diagnostics.add("gate error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            return fail(node, ctx, gate, diagnostics, metrics);
        } catch (Exception e) {
            diagnostics.add("gate error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            return fail(node, ctx, gate, diagnostics, metrics);
        }
    }

    private static NodeResult fail(WorkflowDefinition.Node node, WorkflowContext ctx, String gate,
                                  List<String> diagnostics, Map<String, Object> metrics) {
        return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_BREAKING_CONTRACT_CHANGE, "contract",
                diagnostics, metrics, ErrorCode.ERR_CONTRACT_BREAK, GlobalStatus.RETRYABLE_FAILURE);
    }
}