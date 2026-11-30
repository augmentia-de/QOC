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

public final class GateCompileAndUnit implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "gate_compile_and_unit";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        try {
            Path workspace = GateOptions.workspace(opts);
            int timeout = GateOptions.intValue(opts, "timeout_seconds", 300);
            if (GateOptions.string(opts, "timeout_seconds", "timeoutSeconds").isBlank()) {
                timeout = GateOptions.intValue(opts, "timeout", 300);
            }
            String command = GateOptions.string(opts, "command", "build_command", "buildCommand");
            if (command.isBlank()) {
                // Resolve via GateCommandResolver (profile → detection, wrapper-aware).
                de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy policy =
                        de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy.load(
                                de.augmentia.qoc.workflowrunner.config.FactoryData.fromConfig());
                Path resolvedWorkspace = GateCommandResolver.resolveWorkspace(workspace, opts);
                GateCommandResolver.Result resolved = GateCommandResolver.resolve(opts, resolvedWorkspace, policy.technology());
                if (!resolved.found()) {
                    diagnostics.add("no build file detected and no command configured");
                    return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_COMPILE, "compile", diagnostics, metrics,
                            ErrorCode.ERR_COMPILE_API, GlobalStatus.RETRYABLE_FAILURE);
                }
                command = resolved.command();
                workspace = resolvedWorkspace;
                metrics.put("command_source", resolved.source());
                metrics.put("test_level", resolved.testLevel().name());
            }
            metrics.put("command", command);
            metrics.put("timeout_seconds", timeout);

            if (command.isBlank()) {
                diagnostics.add("no build file detected and no command configured");
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_COMPILE, "compile", diagnostics, metrics,
                        ErrorCode.ERR_COMPILE_API, GlobalStatus.RETRYABLE_FAILURE);
            }

            ProcessRunner.Result proc = ProcessRunner.run(workspace, command, timeout);
            metrics.put("exit_code", proc.exitCode());
            metrics.put("duration_ms", proc.durationMs());
            metrics.put("output_tail", GateOptions.tail(proc.output(), 2000));

            if (proc.timedOut()) {
                diagnostics.add("build timed out after " + timeout + "s");
                return GateSupport.fail(node, ctx, gate, GateStatus.TIMEOUT, "timeout", diagnostics, metrics,
                        null, GlobalStatus.TIMEOUT);
            }

            List<CompilerLogParser.Diagnostic> compilerDiagnostics = CompilerLogParser.parse(proc.output());
            metrics.put("compiler_diagnostics", compilerDiagnostics.size());
            for (CompilerLogParser.Diagnostic d : compilerDiagnostics) {
                diagnostics.add(d.file() + ":" + d.line() + " " + d.code() + " " + d.message());
            }

            String reportsDir = GateOptions.string(opts, "surefire_reports_dir", "surefireReportsDir", "reports_dir", "reportsDir");
            if (reportsDir.isBlank()) reportsDir = "target/surefire-reports";
            Path reports = GateOptions.resolve(workspace, reportsDir);
            SurefireReportParser.TestSummary summary = SurefireReportParser.parse(reports);
            metrics.put("tests_run", summary.tests());
            metrics.put("failures", summary.failures());
            metrics.put("errors", summary.errors());
            metrics.put("skipped", summary.skipped());
            metrics.put("failed_tests", summary.failedTests());
            if (!summary.diagnostics().isEmpty()) {
                diagnostics.addAll(summary.diagnostics());
            }

            boolean compileFailed = !compilerDiagnostics.isEmpty() || proc.exitCode() != 0 && summary.tests() == 0;
            boolean unitFailed = summary.failures() > 0 || summary.errors() > 0;

            if (compilerDiagnostics.isEmpty() && proc.exitCode() != 0 && summary.tests() == 0) {
                // Build failed without compiler diagnostics: treat as compile failure.
                diagnostics.add("build exited with code " + proc.exitCode());
                compileFailed = true;
            }

            if (compileFailed && !unitFailed) {
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_COMPILE, "compile", diagnostics, metrics,
                        ErrorCode.ERR_COMPILE_API, GlobalStatus.RETRYABLE_FAILURE);
            }
            if (unitFailed) {
                if (compilerDiagnostics.isEmpty()) {
                    for (String f : summary.failedTests()) diagnostics.add("failed test: " + f);
                }
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_UNIT_TEST, "unit", diagnostics, metrics,
                        ErrorCode.ERR_TEST_ASSERTION, GlobalStatus.RETRYABLE_FAILURE);
            }

            return GateSupport.pass(node, ctx, gate, GateSupport.structured(gate, GateStatus.PASS, "", diagnostics, metrics));
        } catch (RuntimeException e) {
            diagnostics.add("gate error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_COMPILE, "compile", diagnostics, metrics,
                    ErrorCode.ERR_COMPILE_API, GlobalStatus.RETRYABLE_FAILURE);
        }
    }
}