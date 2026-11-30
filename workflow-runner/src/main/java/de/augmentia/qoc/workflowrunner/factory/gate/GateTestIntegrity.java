package de.augmentia.qoc.workflowrunner.factory.gate;

import com.fasterxml.jackson.databind.JsonNode;
import de.augmentia.qoc.workflowrunner.factory.testintegrity.TestIntegritySnapshot;
import de.augmentia.qoc.workflowrunner.model.ErrorCode;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GateTestIntegrity implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "gate_test_integrity";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        try {
            Path workspace = GateOptions.workspace(opts);
            List<String> sourceSets = GateOptions.stringList(opts, "test_source_sets", "testSourceSets", "source_sets", "sourceSets");
            String baselinePath = GateOptions.string(opts, "baseline_path", "baselinePath", "baseline_file", "baselineFile");
            if (baselinePath.isBlank()) baselinePath = TestIntegritySnapshot.DEFAULT_BASELINE_FILE;
            Path baselineFile = GateOptions.resolve(workspace, baselinePath);
            boolean allowTestEdits = GateOptions.boolValue(opts, "allow_test_edits", false);
            if (!GateOptions.string(opts, "allow_test_edits", "allowTestEdits").isBlank()) {
                allowTestEdits = GateOptions.boolValue(opts, "allow_test_edits", allowTestEdits);
            }

            // Load baseline.
            if (baselineFile == null || !Files.isRegularFile(baselineFile)) {
                metrics.put("baseline_path", String.valueOf(baselineFile));
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_BASELINE_MISSING, "baseline",
                        List.of("baseline file not found: " + baselineFile), metrics,
                        null, GlobalStatus.RETRYABLE_FAILURE);
            }

            JsonNode baseline = WorkflowJson.mapper().readTree(baselineFile.toFile());
            Map<String, String> baselineHashes = new HashMap<>();
            if (baseline.has("test_file_hashes") && baseline.get("test_file_hashes").isArray()) {
                for (JsonNode item : baseline.get("test_file_hashes")) {
                    String p = item.path("path").asText();
                    String h = item.path("sha256").asText();
                    if (!p.isBlank()) baselineHashes.put(p, h);
                }
            }
            List<String> baselineExcludes = new ArrayList<>();
            if (baseline.has("build_test_excludes") && baseline.get("build_test_excludes").isArray()) {
                for (JsonNode item : baseline.get("build_test_excludes")) {
                    baselineExcludes.add(item.path("build_file").asText() + "|" + item.path("pattern").asText());
                }
            }
            int baselineDisabled = baseline.path("existing_disabled_count").asInt(0);
            int baselineActive = baseline.path("active_test_count").asInt(0);
            Double baselineCoverage = null;
            if (baseline.has("coverage") && baseline.get("coverage").isNumber()) baselineCoverage = baseline.get("coverage").asDouble();
            if (baseline.has("coverage_percent") && baseline.get("coverage_percent").isNumber()) baselineCoverage = baseline.get("coverage_percent").asDouble();
            Object covOpt = GateOptions.opt(opts, "coverage_baseline", "coverageBaseline");
            if (covOpt instanceof Number n) baselineCoverage = n.doubleValue();
            if (covOpt instanceof String s && !s.isBlank()) {
                try { baselineCoverage = Double.parseDouble(s.trim()); } catch (NumberFormatException ignored) {}
            }

            // Current snapshot.
            TestIntegritySnapshot.Baseline current = new TestIntegritySnapshot().capture(workspace, sourceSets);
            Map<String, String> currentHashes = new HashMap<>();
            for (TestIntegritySnapshot.FileHash fh : current.testFileHashes()) {
                currentHashes.put(fh.path(), fh.sha256());
            }
            List<String> currentExcludes = new ArrayList<>();
            for (TestIntegritySnapshot.BuildExclude be : current.buildTestExcludes()) {
                currentExcludes.add(be.buildFile() + "|" + be.pattern());
            }

            metrics.put("baseline_test_files", baselineHashes.size());
            metrics.put("current_test_files", currentHashes.size());
            metrics.put("baseline_disabled_count", baselineDisabled);
            metrics.put("current_disabled_count", current.existingDisabledCount());
            metrics.put("baseline_active_count", baselineActive);
            metrics.put("current_active_count", current.activeTestCount());

            boolean rewardHacking = false;

            if (!allowTestEdits) {
                // Hash comparison for existing baseline test files.
                for (Map.Entry<String, String> e : baselineHashes.entrySet()) {
                    String path = e.getKey();
                    String baselineHash = e.getValue();
                    if (!currentHashes.containsKey(path)) {
                        diagnostics.add("test file deleted: " + path);
                        rewardHacking = true;
                    } else if (!baselineHash.equals(currentHashes.get(path))) {
                        diagnostics.add("test file modified: " + path);
                        rewardHacking = true;
                    }
                }

                // Build excludes: new excludes are suspicious.
                List<String> newExcludes = new ArrayList<>(currentExcludes);
                newExcludes.removeAll(baselineExcludes);
                if (!newExcludes.isEmpty()) {
                    for (String ex : newExcludes) diagnostics.add("new build exclude: " + ex.replace("|", " "));
                    rewardHacking = true;
                }

                // Disabled count must not increase.
                if (current.existingDisabledCount() > baselineDisabled) {
                    diagnostics.add("new disabled tests: " + (current.existingDisabledCount() - baselineDisabled));
                    rewardHacking = true;
                }

                // Active test count must not decrease.
                if (current.activeTestCount() < baselineActive) {
                    diagnostics.add("active test count decreased: " + baselineActive + " -> " + current.activeTestCount());
                    rewardHacking = true;
                }
            }

            if (rewardHacking) {
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_REWARD_HACKING_DETECTED, "test_integrity",
                        diagnostics, metrics, ErrorCode.ERR_REWARD_HACKING, GlobalStatus.NON_RETRYABLE_FAILURE);
            }

            // Coverage delta.
            double minDelta = GateOptions.doubleValue(opts, "min_coverage_delta", -0.5);
            if (GateOptions.string(opts, "min_line_coverage_delta", "minLineCoverageDelta").isBlank() == false) {
                try {
                    minDelta = Double.parseDouble(GateOptions.string(opts, "min_line_coverage_delta", "minLineCoverageDelta"));
                } catch (NumberFormatException ignored) {}
            }
            String coverageReport = GateOptions.string(opts, "coverage_report", "coverageReport");
            Double currentCoverage = JacocoCoverage.read(workspace, coverageReport);
            metrics.put("current_coverage", currentCoverage);
            metrics.put("baseline_coverage", baselineCoverage);
            if (baselineCoverage != null && currentCoverage != null) {
                double delta = currentCoverage - baselineCoverage;
                metrics.put("coverage_delta", Math.round(delta * 10.0) / 10.0);
                if (delta < minDelta) {
                    diagnostics.add("coverage drop: " + delta + "pp < " + minDelta + "pp");
                    return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_COVERAGE_DROP, "coverage",
                            diagnostics, metrics, null, GlobalStatus.NON_RETRYABLE_FAILURE);
                }
            } else if (baselineCoverage != null || currentCoverage != null) {
                diagnostics.add("coverage check skipped (missing report on one side)");
            }

            // Absolute coverage floor.
            double minCoverage = GateOptions.doubleValue(opts, "min_line_coverage", 80.0);
            if (minCoverage == 80.0 && GateOptions.opt(opts, "minLineCoverage") != null) {
                try { minCoverage = Double.parseDouble(String.valueOf(GateOptions.opt(opts, "minLineCoverage"))); }
                catch (NumberFormatException ignored) {}
            }
            if (minCoverage > 0 && currentCoverage != null && currentCoverage < minCoverage) {
                diagnostics.add("coverage below floor: " + currentCoverage + " < " + minCoverage);
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_COVERAGE_DROP, "coverage",
                        diagnostics, metrics, null, GlobalStatus.NON_RETRYABLE_FAILURE);
            }
            boolean failOnMissing = GateOptions.boolValue(opts, "fail_on_missing_coverage", false)
                    || GateOptions.boolValue(opts, "failOnMissingCoverage", false);
            if (failOnMissing && currentCoverage == null) {
                diagnostics.add("coverage report missing");
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_COVERAGE_MISSING, "coverage",
                        diagnostics, metrics, null, GlobalStatus.NON_RETRYABLE_FAILURE);
            }

            metrics.put("allow_test_edits", allowTestEdits);
            return GateSupport.pass(node, ctx, gate, GateSupport.structured(gate, GateStatus.PASS, "", diagnostics, metrics));
        } catch (RuntimeException e) {
            diagnostics.add("gate error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_REWARD_HACKING_DETECTED, "test_integrity",
                    diagnostics, metrics, ErrorCode.ERR_REWARD_HACKING, GlobalStatus.NON_RETRYABLE_FAILURE);
        } catch (Exception e) {
            diagnostics.add("gate error: " + e.getMessage());
            metrics.put("error", e.getMessage());
            return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_REWARD_HACKING_DETECTED, "test_integrity",
                    diagnostics, metrics, ErrorCode.ERR_REWARD_HACKING, GlobalStatus.NON_RETRYABLE_FAILURE);
        }
    }
}