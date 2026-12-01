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

public final class GatePersistenceAndIntegration implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "gate_persistence_and_integration";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        List<String> skipped = new ArrayList<>();
        try {
            Path workspace = GateOptions.workspace(opts);
            workspace = GateCommandResolver.resolveWorkspace(workspace, opts);
            int maxQueries = GateOptions.intValue(opts, "max_queries_per_operation", 5);
            if (GateOptions.string(opts, "max_queries_per_operation", "maxQueriesPerOperation").isBlank()) {
                maxQueries = GateOptions.intValue(opts, "max_queries_per_slice_operation", 5);
            }

            // Flyway dry-run.
            String flywayCommand = GateOptions.string(opts, "flyway_command", "flywayCommand", "flyway_dry_run_command");
            boolean flywayRequired = GateOptions.boolValue(opts, "require_flyway", true);
            if (GateOptions.string(opts, "require_flyway_or_liquibase_dry_run", "requireFlyway").isBlank() == false) {
                flywayRequired = GateOptions.boolValue(opts, "require_flyway_or_liquibase_dry_run", flywayRequired);
            }
            // Phase 1.3: fail-closed — ask FactoryPolicy instead of checking directory existence.
            // If flyway is required and migration is expected but no command configured, fail.
            de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy policy =
                    de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy.load(
                            de.augmentia.qoc.workflowrunner.config.FactoryData.fromConfig());
            boolean migrationExpected = policy.technology().gates().requireFlyway()
                    || Files.isDirectory(workspace.resolve("src/main/resources/db/migration"));
            if (flywayCommand.isBlank() && flywayRequired && migrationExpected) {
                String profileCmd = policy.technology().commands().migration();
                if (!profileCmd.isBlank()) {
                    flywayCommand = profileCmd;
                }
            }
            if (flywayCommand.isBlank() && flywayRequired && migrationExpected) {
                diagnostics.add("persistence gate requires migration command but none configured");
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_NO_MIGRATION_COMMAND, "schema_migration",
                        diagnostics, metrics, ErrorCode.ERR_SCHEMA_CONFLICT, GlobalStatus.RETRYABLE_FAILURE);
            }
            metrics.put("flyway_command", flywayCommand);
            if (!flywayCommand.isBlank()) {
                ProcessRunner.Result flyway = ProcessRunner.run(workspace, flywayCommand, GateOptions.intValue(opts, "flyway_timeout_seconds", 300));
                metrics.put("flyway_exit_code", flyway.exitCode());
                metrics.put("flyway_duration_ms", flyway.durationMs());
                metrics.put("flyway_output_tail", GateOptions.tail(flyway.output(), 2000));
                if (flyway.timedOut() || flyway.exitCode() != 0) {
                    diagnostics.add("flyway dry-run failed (exit " + flyway.exitCode() + ")");
                    return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_SCHEMA_MIGRATION, "schema_migration",
                            diagnostics, metrics, ErrorCode.ERR_SCHEMA_CONFLICT, GlobalStatus.RETRYABLE_FAILURE);
                }
            } else {
                diagnostics.add("flyway dry-run skipped (no command configured)");
                skipped.add("flyway");
            }

            // SQL query counter (from option or report file).
            Map<String, Object> queryCounts = readQueryCounts(opts, workspace);
            metrics.put("query_counts", queryCounts);
            if (!queryCounts.isEmpty()) {
                SqlQueryCounter counter = new SqlQueryCounter();
                for (Map.Entry<String, Object> e : queryCounts.entrySet()) {
                    counter.beginOperation(e.getKey());
                    int n = (e.getValue() instanceof Number num) ? num.intValue() : parseInt(String.valueOf(e.getValue()));
                    for (int i = 0; i < n; i++) counter.recordQuery();
                    counter.endOperation();
                }
                List<String> violations = counter.violations(maxQueries);
                metrics.put("max_queries_per_operation", counter.maxQueriesPerOperation());
                if (!violations.isEmpty()) {
                    diagnostics.addAll(violations);
                    return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_N_PLUS_ONE_THRESHOLD, "n_plus_one",
                            diagnostics, metrics, ErrorCode.ERR_N_PLUS_ONE_QUERY, GlobalStatus.RETRYABLE_FAILURE);
                }
            } else {
                diagnostics.add("sql query-count check skipped (no data)");
                skipped.add("sql_query_count");
            }

            // Integration tests (optional).
            String integrationCommand = GateOptions.string(opts, "integration_test_command", "integrationTestCommand");
            if (integrationCommand.isBlank()) {
                // Resolve via GateCommandResolver (profile → detection, wrapper-aware).
                de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy intPolicy =
                        de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy.load(
                                de.augmentia.qoc.workflowrunner.config.FactoryData.fromConfig());
                GateCommandResolver.Result resolved = GateCommandResolver.resolve(opts, workspace, intPolicy.technology());
                if (resolved.found() && !resolved.command().isBlank()) {
                    integrationCommand = resolved.command();
                }
            }
            metrics.put("integration_command", integrationCommand);
            if (!integrationCommand.isBlank()) {
                ProcessRunner.Result integration = ProcessRunner.run(workspace, integrationCommand,
                        GateOptions.intValue(opts, "integration_timeout_seconds", 300));
                metrics.put("integration_exit_code", integration.exitCode());
                metrics.put("integration_duration_ms", integration.durationMs());
                metrics.put("integration_output_tail", GateOptions.tail(integration.output(), 2000));
                if (integration.timedOut() || integration.exitCode() != 0) {
                    diagnostics.add("integration tests failed (exit " + integration.exitCode() + ")");
                    return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_INTEGRATION_TEST, "integration",
                            diagnostics, metrics, ErrorCode.ERR_TEST_ASSERTION, GlobalStatus.RETRYABLE_FAILURE);
                }
            } else {
                diagnostics.add("integration test check skipped (no command configured)");
                skipped.add("integration");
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
            return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_SCHEMA_MIGRATION, "schema_migration", diagnostics, metrics,
                    ErrorCode.ERR_SCHEMA_CONFLICT, GlobalStatus.RETRYABLE_FAILURE);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readQueryCounts(Map<String, Object> opts, Path workspace) {
        Object value = GateOptions.opt(opts, "query_counts", "queryCounts", "sql_query_counts");
        if (value instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getKey() != null) out.put(String.valueOf(e.getKey()), e.getValue());
            }
            return out;
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                Object parsed = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(s, Object.class);
                if (parsed instanceof Map<?, ?> m) {
                    Map<String, Object> out = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        if (e.getKey() != null) out.put(String.valueOf(e.getKey()), e.getValue());
                    }
                    return out;
                }
            } catch (Exception ignored) {
            }
        }
        // Report file fallback.
        String reportPath = GateOptions.string(opts, "query_counts_report", "queryCountsReport");
        if (reportPath.isBlank()) reportPath = "target/sql-query-counts.json";
        Path report = GateOptions.resolve(workspace, reportPath);
        if (report != null && java.nio.file.Files.isRegularFile(report)) {
            try {
                Object parsed = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(report.toFile(), Object.class);
                if (parsed instanceof Map<?, ?> m) {
                    Map<String, Object> out = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        if (e.getKey() != null) out.put(String.valueOf(e.getKey()), e.getValue());
                    }
                    return out;
                }
            } catch (Exception ignored) {
            }
        }
        return Map.of();
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}