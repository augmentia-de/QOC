package de.augmentia.qoc.workflowrunner.factory.gate;

import de.augmentia.qoc.workflowrunner.factory.security.SecretScanner;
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

public final class GateSecuritySupplyChain implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        String gate = "gate_security_supply_chain";
        List<String> diagnostics = new ArrayList<>();
        Map<String, Object> metrics = new LinkedHashMap<>();
        List<String> skipped = new ArrayList<>();
        try {
            Path workspace = GateOptions.workspace(opts);
            workspace = GateCommandResolver.resolveWorkspace(workspace, opts);

            // Secret scan.
            List<String> scanRoots = GateOptions.stringList(opts, "secret_scan_paths", "secretScanPaths");
            if (scanRoots.isEmpty()) {
                de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy policy =
                        de.augmentia.qoc.workflowrunner.factory.governance.FactoryPolicy.load(
                                de.augmentia.qoc.workflowrunner.config.FactoryData.fromConfig());
                scanRoots = policy.technology().secretScanPaths();
                if (scanRoots.isEmpty()) scanRoots = List.of("src");
            }
            List<SecretScanner.Finding> findings = SecretScanner.scan(workspace, scanRoots);
            metrics.put("secret_findings", findings.size());
            for (SecretScanner.Finding f : findings) {
                diagnostics.add("secret detected: " + f.type() + " in " + f.path() + ":" + f.line() + " (" + f.preview() + ")");
            }
            boolean secretDetected = !findings.isEmpty();

            // License check.
            List<String> allowedLicenses = GateOptions.stringList(opts, "allowed_licenses", "allowedLicenses");
            if (allowedLicenses.isEmpty()) {
                allowedLicenses = List.of("Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0");
            }
            List<String> disallowedLicenses = new ArrayList<>();
            // From option list of licenses.
            List<String> licenses = GateOptions.stringList(opts, "licenses");
            for (String lic : licenses) {
                if (!allowedLicenses.contains(lic)) disallowedLicenses.add(lic);
            }
            // From map dependency->license.
            Object licenseMap = GateOptions.opt(opts, "license_map", "licenseMap", "dependency_licenses");
            if (licenseMap instanceof Map<?, ?> m) {
                for (Object v : m.values()) {
                    String lic = String.valueOf(v);
                    if (!allowedLicenses.contains(lic) && !disallowedLicenses.contains(lic)) {
                        disallowedLicenses.add(lic);
                    }
                }
            }
            // From report file.
            String licenseReport = GateOptions.string(opts, "license_report", "licenseReport");
            if (licenseReport.isBlank()) licenseReport = "target/dependency-licenses.json";
            Path lr = GateOptions.resolve(workspace, licenseReport);
            if (lr != null && Files.isRegularFile(lr)) {
                try {
                    Object parsed = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(lr.toFile(), Object.class);
                    collectLicenses(parsed, allowedLicenses, disallowedLicenses);
                } catch (Exception e) {
                    diagnostics.add("cannot parse license report: " + e.getMessage());
                }
            }
            metrics.put("disallowed_licenses", disallowedLicenses);
            boolean licenseFailed = !disallowedLicenses.isEmpty();
            if (licenseFailed) {
                for (String lic : disallowedLicenses) diagnostics.add("disallowed license: " + lic);
            }

            // Dependency check / CVE (optional).
            String depCommand = GateOptions.string(opts, "dependency_check_command", "dependencyCheckCommand", "sca_command");
            boolean cveFailed = false;
            if (!depCommand.isBlank()) {
                ProcessRunner.Result r = ProcessRunner.run(workspace, depCommand, GateOptions.intValue(opts, "dependency_check_timeout_seconds", 600));
                metrics.put("dependency_check_exit_code", r.exitCode());
                metrics.put("dependency_check_output_tail", GateOptions.tail(r.output(), 2000));
                if (r.timedOut()) {
                    diagnostics.add("dependency check timed out");
                    cveFailed = true;
                } else if (r.exitCode() == 127 || (r.output() != null && r.output().toLowerCase().contains("not found"))) {
                    diagnostics.add("dependency-check not installed; skipped");
                    skipped.add("dependency_check");
                } else if (r.exitCode() != 0) {
                    cveFailed = true;
                    diagnostics.add("critical vulnerability detected (dependency-check exit " + r.exitCode() + ")");
                }
            } else {
                diagnostics.add("dependency check skipped (no command configured)");
                skipped.add("dependency_check");
            }

            // SAST (optional).
            String sastCommand = GateOptions.string(opts, "semgrep_command", "semgrepCommand", "sast_command");
            if (!sastCommand.isBlank()) {
                ProcessRunner.Result r = ProcessRunner.run(workspace, sastCommand, GateOptions.intValue(opts, "sast_timeout_seconds", 600));
                metrics.put("sast_exit_code", r.exitCode());
                metrics.put("sast_output_tail", GateOptions.tail(r.output(), 2000));
                if (r.timedOut()) {
                    diagnostics.add("sast timed out");
                    cveFailed = true;
                } else if (r.exitCode() == 127 || (r.output() != null && r.output().toLowerCase().contains("not found"))) {
                    diagnostics.add("semgrep not installed; skipped");
                    skipped.add("sast");
                } else if (r.exitCode() != 0) {
                    cveFailed = true;
                    diagnostics.add("sast findings detected (semgrep exit " + r.exitCode() + ")");
                }
            } else {
                diagnostics.add("sast check skipped (no command configured)");
                skipped.add("sast");
            }

            metrics.put("allowed_licenses", allowedLicenses);

            if (secretDetected) {
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_SECRET_DETECTED, "secrets", diagnostics, metrics,
                        ErrorCode.ERR_POLICY_VIOLATION, GlobalStatus.POLICY_REJECTED);
            }
            if (licenseFailed) {
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_LICENSE, "licenses", diagnostics, metrics,
                        ErrorCode.ERR_POLICY_VIOLATION, GlobalStatus.POLICY_REJECTED);
            }
            if (cveFailed) {
                return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_CRITICAL_VULNERABILITY, "supply_chain", diagnostics, metrics,
                        ErrorCode.ERR_CVE_CRITICAL, GlobalStatus.NON_RETRYABLE_FAILURE);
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
            return GateSupport.fail(node, ctx, gate, GateStatus.FAIL_SECRET_DETECTED, "secrets", diagnostics, metrics,
                    ErrorCode.ERR_POLICY_VIOLATION, GlobalStatus.POLICY_REJECTED);
        }
    }

    @SuppressWarnings("unchecked")
    private static void collectLicenses(Object parsed, List<String> allowed, List<String> disallowed) {
        if (parsed instanceof Map<?, ?> m) {
            for (Object v : m.values()) {
                String lic = String.valueOf(v);
                if (!allowed.contains(lic) && !disallowed.contains(lic)) disallowed.add(lic);
            }
        } else if (parsed instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String s) {
                    if (!allowed.contains(s) && !disallowed.contains(s)) disallowed.add(s);
                } else if (item instanceof Map<?, ?> m) {
                    Object lic = m.get("license");
                    if (lic == null) lic = m.get("licenseId");
                    if (lic != null) {
                        String ls = String.valueOf(lic);
                        if (!allowed.contains(ls) && !disallowed.contains(ls)) disallowed.add(ls);
                    }
                }
            }
        }
    }
}