package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.model.ErrorCode;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.factory.buildtool.BuildToolDetector;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GateArchitectureAndQuality implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "gate_architecture_and_quality";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        List<String> skipped = new ArrayList<>();
        try {
            Path workspace = GateOptions.workspace(opts);
            workspace = GateCommandResolver.resolveWorkspace(workspace, opts);

            // ArchUnit command.
            String archunitCommand = GateOptions.string(opts, "archunit_command", "archunitCommand");
            if (archunitCommand.isBlank() && GateOptions.boolValue(opts, "run_archunit", false)) {
                de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy policy =
                        de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy.load(
                                de.augmentia.qoc.workflowrunner.config.FactoryData.fromConfig());
                String profileCmd = policy.technology().commands().archunit();
                if (!profileCmd.isBlank()) {
                    archunitCommand = profileCmd;
                } else {
                    BuildToolDetector.Result build = BuildToolDetector.detect(workspace);
                    String mvn = build.wrapper() ? "./mvnw" : "mvn";
                    archunitCommand = mvn + " -q test -Dtest=ArchitectureTest";
                }
            }
            // Apply module_path.
            Path archWorkspace = GateCommandResolver.resolveWorkspace(workspace, opts);
            metrics.put("archunit_command", archunitCommand);

            boolean archunitFailed = false;
            if (!archunitCommand.isBlank()) {
                ProcessRunner.Result r = ProcessRunner.run(archWorkspace, archunitCommand, GateOptions.intValue(opts, "archunit_timeout_seconds", 600));
                metrics.put("archunit_exit_code", r.exitCode());
                metrics.put("archunit_duration_ms", r.durationMs());
                metrics.put("archunit_output_tail", GateOptions.tail(r.output(), 2000));
                if (r.timedOut() || r.exitCode() != 0) {
                    archunitFailed = true;
                    diagnostics.add("archunit suite failed (exit " + r.exitCode() + ")");
                }
            } else {
                diagnostics.add("archunit check skipped (no command configured)");
                skipped.add("archunit");
            }

            // Clone detection.
            List<String> sourcePaths = GateOptions.stringList(opts, "source_paths", "sourcePaths");
            if (sourcePaths.isEmpty()) sourcePaths = List.of("src");
            int minLines = GateOptions.intValue(opts, "clone_min_lines", 5);
            CloneDetector.CloneReport cloneReport = CloneDetector.detect(workspace, sourcePaths, minLines);
            metrics.put("clone_windows", cloneReport.cloneWindows());
            metrics.put("files_scanned", cloneReport.filesScanned());
            if (!cloneReport.cloneLocations().isEmpty()) {
                diagnostics.add("clone locations: " + String.join("; ", cloneReport.cloneLocations().stream().limit(5).toList()));
            }

            // Smell detection.
            int emptyCatch = 0;
            int todoMarkers = 0;
            List<Path> sourceFiles = collectSourceFiles(workspace, sourcePaths);
            for (Path file : sourceFiles) {
                try {
                    String text = Files.readString(file);
                    var m = java.util.regex.Pattern.compile("catch\\s*\\([^)]*\\)\\s*\\{\\s*\\}").matcher(text);
                    while (m.find()) emptyCatch++;
                    var t = java.util.regex.Pattern.compile("(?i)//\\s*(TODO|FIXME)").matcher(text);
                    while (t.find()) todoMarkers++;
                } catch (Exception ignored) {
                }
            }
            int designSmells = emptyCatch;
            int implementationSmells = todoMarkers;
            metrics.put("design_smells", designSmells);
            metrics.put("implementation_smells", implementationSmells);
            metrics.put("empty_catch_blocks", emptyCatch);

            // Baselines (optional).
            Integer baselineClones = readIntOpt(opts, "clone_baseline", "cloneBaseline");
            Integer baselineDesign = readIntOpt(opts, "design_smell_baseline", "designSmellBaseline");
            Integer baselineImpl = readIntOpt(opts, "implementation_smell_baseline", "implementationSmellBaseline");

            int maxNewDesign = GateOptions.intValue(opts, "max_new_design_smells", 0);
            int maxNewImpl = GateOptions.intValue(opts, "max_new_implementation_smells", 2);

            boolean cloneOrSmellRegression = false;
            if (baselineClones != null && cloneReport.cloneWindows() > baselineClones) {
                diagnostics.add("clone regression: " + baselineClones + " -> " + cloneReport.cloneWindows());
                cloneOrSmellRegression = true;
            }
            if (baselineDesign != null && (designSmells - baselineDesign) > maxNewDesign) {
                diagnostics.add("design smell regression: " + baselineDesign + " -> " + designSmells);
                cloneOrSmellRegression = true;
            } else if (baselineDesign == null && designSmells > maxNewDesign && maxNewDesign == 0 && designSmells > 0) {
                // No baseline: treat any empty-catch as regression only if configured strict.
                if (GateOptions.boolValue(opts, "strict_smells", false)) {
                    diagnostics.add("design smell detected: " + designSmells + " empty catch blocks");
                    cloneOrSmellRegression = true;
                }
            }
            if (baselineImpl != null && (implementationSmells - baselineImpl) > maxNewImpl) {
                diagnostics.add("implementation smell regression: " + baselineImpl + " -> " + implementationSmells);
                cloneOrSmellRegression = true;
            }

            // Forbidden empty catch (policy).
            if (GateOptions.boolValue(opts, "forbid_empty_catch_blocks", false) && emptyCatch > 0) {
                diagnostics.add("empty catch blocks forbidden: " + emptyCatch);
                cloneOrSmellRegression = true;
            }

            if (archunitFailed) {
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_ARCHUNIT, "archunit", diagnostics, metrics,
                        ErrorCode.ERR_ARCHUNIT_VIOLATION, GlobalStatus.RETRYABLE_FAILURE);
            }
            if (cloneOrSmellRegression) {
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_CLONE_OR_SMELL_REGRESSION, "quality", diagnostics, metrics,
                        ErrorCode.ERR_SMELL_OR_CLONE, GlobalStatus.RETRYABLE_FAILURE);
            }

            metrics.put("skipped", skipped);
            boolean failOnSkip = GateOptions.boolValue(opts, "fail_on_skip", false) || GateOptions.boolValue(opts, "failOnSkip", false);
            if (failOnSkip && !skipped.isEmpty()) {
                diagnostics.add("required check skipped: " + skipped);
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_SKIPPED_REQUIRED_CHECK, "skipped",
                        diagnostics, metrics, ErrorCode.ERR_POLICY_VIOLATION, GlobalStatus.RETRYABLE_FAILURE);
            }
            return GateSupport.pass(node, ctx, gate, GateSupport.structured(gate, GateStatus.PASS, "", diagnostics, metrics));
        } catch (RuntimeException e) {
            diagnostics.add("gate error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_ARCHUNIT, "archunit", diagnostics, metrics,
                    ErrorCode.ERR_ARCHUNIT_VIOLATION, GlobalStatus.RETRYABLE_FAILURE);
        }
    }

    private static List<Path> collectSourceFiles(Path workspace, List<String> roots) {
        List<Path> out = new ArrayList<>();
        List<String> effective = (roots == null || roots.isEmpty()) ? List.of("src") : roots;
        for (String root : effective) {
            Path start = (root == null || root.isBlank()) ? workspace : workspace.resolve(root).normalize();
            if (!start.startsWith(workspace)) start = workspace;
            if (Files.isRegularFile(start)) {
                out.add(start);
                continue;
            }
            if (!Files.isDirectory(start)) continue;
            try (var stream = Files.walk(start)) {
                stream.filter(Files::isRegularFile).forEach(out::add);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private static Integer readIntOpt(Map<String, Object> opts, String... names) {
        Object v = GateOptions.opt(opts, names);
        if (v == null) return null;
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        if (v instanceof com.fasterxml.jackson.databind.JsonNode n && n.isNumber()) return n.asInt();
        return null;
    }
}