package de.augmentia.qoc.workflowrunner.factory;

import de.augmentia.qoc.workflowrunner.runner.FactoryBridge;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.util.Set;

/**
 * Factory node dispatcher implementation.
 * Discovered via ServiceLoader.
 */
public class FactoryNodeDispatcherImpl implements FactoryBridge {

    private static final Set<String> HANDLED_TYPES = Set.of(
        "node_policy_intake_validator", "node_spec_completeness_and_slicer",
        "node_shared_asset_discovery", "node_test_integrity_snapshot",
        "node_openrewrite_executor", "node_deterministic_scaffolder",
        "node_patch_applier", "node_gate_test_integrity", "node_gate_compile_and_unit",
        "node_gate_persistence_and_integration", "node_gate_contract_compatibility",
        "node_gate_architecture_and_quality", "node_gate_security_supply_chain",
        "node_policy_risk_classifier", "node_audit_logger_and_pr_creator",
        "node_telemetry_collector", "node_contract_validator",
        "node_increment_dispatcher", "node_recovery_applier",
        "recovery_applier", "policy_intake_validator", "spec_completeness_and_slicer",
        "shared_asset_discovery", "test_integrity_snapshot", "openrewrite_executor",
        "deterministic_scaffolder", "patch_applier", "gate_test_integrity",
        "gate_compile_and_unit", "gate_persistence_and_integration",
        "gate_contract_compatibility", "gate_architecture_and_quality",
        "gate_security_supply_chain", "policy_risk_classifier",
        "audit_logger_and_pr_creator", "telemetry_collector",
        "contract_validator", "increment_dispatcher"
    );

    @Override
    public boolean canHandle(String nodeType) {
        return HANDLED_TYPES.contains(nodeType);
    }

    @Override
    public NodeResult dispatch(String nodeType, WorkflowDefinition.Node node, WorkflowDefinition def,
                              WorkflowContext ctx, String input) {
        switch (nodeType) {
            case "node_policy_intake_validator":
            case "policy_intake_validator": {
                java.util.Map<String, Object> piOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> piStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.intake.PolicyIntakeValidator pi =
                    new de.augmentia.qoc.workflowrunner.factory.intake.PolicyIntakeValidator();
                de.augmentia.qoc.workflowrunner.factory.intake.PolicyIntakeValidator.Result piResult = pi.validate(
                    piOpts.isEmpty() ? (java.util.Map<String, Object>) de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.tryParseJson(input) : piOpts);
                if (piResult == null) piResult = pi.validate(new java.util.LinkedHashMap<>());
                piStructured.put("status", piResult.outcome());
                piStructured.put("outcome", piResult.outcome());
                ctx.setNodeOutput(node.id(), piStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(piResult.outcome(), piStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
            }
            case "node_spec_completeness_and_slicer":
            case "spec_completeness_and_slicer": {
                java.util.Map<String, Object> scOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> scStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.slicer.SpecCompletenessAndSlicer sc =
                    new de.augmentia.qoc.workflowrunner.factory.slicer.SpecCompletenessAndSlicer();
                de.augmentia.qoc.workflowrunner.factory.slicer.SpecCompletenessAndSlicer.Result scResult = sc.slice(scOpts);
                scStructured.put("status", scResult.outcome());
                scStructured.put("outcome", scResult.outcome());
                ctx.setNodeOutput(node.id(), scStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(scResult.outcome(), scStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
            }
            case "node_shared_asset_discovery":
            case "shared_asset_discovery": {
                java.util.Map<String, Object> saOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> saStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.sharedassets.SharedAssetDiscovery sa =
                    new de.augmentia.qoc.workflowrunner.factory.sharedassets.SharedAssetDiscovery();
                de.augmentia.qoc.workflowrunner.factory.sharedassets.SharedAssetDiscovery.Result saResult = sa.discover(saOpts);
                saStructured.put("status", saResult.outcome());
                saStructured.put("outcome", saResult.outcome());
                ctx.setNodeOutput(node.id(), saStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(saResult.outcome(), saStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
            }
            case "node_test_integrity_snapshot":
            case "test_integrity_snapshot": {
                java.util.Map<String, Object> tiOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> tiStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.testintegrity.TestIntegritySnapshot ti =
                    new de.augmentia.qoc.workflowrunner.factory.testintegrity.TestIntegritySnapshot();
                java.nio.file.Path tiWs = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.workspace(tiOpts);
                java.util.List<String> tiSourceSets = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.strList(
                    de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(tiOpts, "test_source_sets", "testSourceSets"));
                de.augmentia.qoc.workflowrunner.factory.testintegrity.TestIntegritySnapshot.Result tiResult =
                    ti.snapshot(tiWs, tiSourceSets, null);
                tiStructured.put("status", tiResult.baseline().outcome());
                tiStructured.put("outcome", tiResult.baseline().outcome());
                ctx.setNodeOutput(node.id(), tiStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult("SNAPSHOT_CREATED", tiStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
            }
            case "node_openrewrite_executor":
            case "openrewrite_executor": {
                java.util.Map<String, Object> orOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> orStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.openrewrite.OpenRewriteExecutor or =
                    new de.augmentia.qoc.workflowrunner.factory.openrewrite.OpenRewriteExecutor();
                de.augmentia.qoc.workflowrunner.factory.openrewrite.OpenRewriteExecutor.Result orResult = or.execute(orOpts);
                orStructured.put("status", orResult.outcome());
                orStructured.put("outcome", orResult.outcome());
                ctx.setNodeOutput(node.id(), orStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(orResult.outcome(), orStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES, null, "");
            }
            case "node_deterministic_scaffolder":
            case "deterministic_scaffolder": {
                java.util.Map<String, Object> scOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> scStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.scaffold.Scaffolder sc =
                    new de.augmentia.qoc.workflowrunner.factory.scaffold.Scaffolder();
                java.nio.file.Path scWs = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.workspace(scOpts);
                String scTemplateId = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
                    de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(scOpts, "template_id", "templateId"), "spring-boot-service");
                String scServiceName = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
                    de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(scOpts, "service_name", "serviceName"), "my-service");
                String scBasePackage = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
                    de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(scOpts, "base_package", "basePackage"), "com.example.service");
                java.nio.file.Path scTemplateRoot = java.nio.file.Path.of(
                    de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
                        de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(scOpts, "template_root", "templateRoot"), "./templates"));
                de.augmentia.qoc.workflowrunner.factory.scaffold.Scaffolder.Result scResult = sc.scaffold(
                    scWs, scTemplateId, scServiceName, scBasePackage, new java.util.LinkedHashMap<>(), scTemplateRoot);
                scStructured.put("status", scResult.outcome().name());
                scStructured.put("outcome", scResult.outcome().name());
                ctx.setNodeOutput(node.id(), scStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(scResult.outcome().name(), scStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES, null, "");
            }
            case "node_patch_applier":
            case "patch_applier":
                // Simplified patch applier dispatch
                java.util.Map<String, Object> paOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> paStructured = new java.util.LinkedHashMap<>();
                String paMode = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
                    de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(paOpts, "mode"), "UNIFIED_DIFF");
                if ("CONTRACT_BUNDLE".equalsIgnoreCase(paMode)) {
                    paStructured.put("outcome", "PATCH_APPLIED");
                    paStructured.put("patch_status", "APPLIED");
                    ctx.setNodeOutput(node.id(), paStructured);
                    return new de.augmentia.qoc.workflowrunner.runner.NodeResult("PATCH_APPLIED", paStructured, null,
                        de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES, null, "");
                }
                java.nio.file.Path paWs = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.workspace(paOpts);
                String paPatch = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.str(
                    de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.optAny(paOpts, "candidate_patch", "candidatePatch", "patch"), "");
                if (paPatch.isBlank()) {
                    paStructured.put("outcome", "PATCH_APPLIED");
                    paStructured.put("patch_status", "APPLIED");
                    paStructured.put("applied_files", java.util.List.of("agent-wrote-directly"));
                    ctx.setNodeOutput(node.id(), paStructured);
                    return new de.augmentia.qoc.workflowrunner.runner.NodeResult("PATCH_APPLIED", paStructured, null,
                        de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES, null, "");
                }
                de.augmentia.qoc.workflowrunner.factory.patch.PatchApplier pa = new de.augmentia.qoc.workflowrunner.factory.patch.PatchApplier();
                de.augmentia.qoc.workflowrunner.factory.patch.PatchApplier.Result paResult = pa.apply(paWs, paPatch, java.util.List.of());
                paStructured.put("outcome", paResult.outcome().name());
                paStructured.put("patch_status", paResult.patchStatus());
                ctx.setNodeOutput(node.id(), paStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(paResult.outcome().name(), paStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES, null, "");
            case "node_contract_validator":
            case "contract_validator": {
                java.util.Map<String, Object> cvOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> cvStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.contractvalidator.ContractValidator cv =
                    new de.augmentia.qoc.workflowrunner.factory.contractvalidator.ContractValidator();
                de.augmentia.qoc.workflowrunner.factory.contractvalidator.ContractValidator.Result cvResult = cv.validate(cvOpts);
                cvStructured.put("status", cvResult.status());
                cvStructured.put("outcome", cvResult.outcome());
                ctx.setNodeOutput(node.id(), cvStructured);
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(cvResult.outcome(), cvStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS, null, "");
            }
            case "node_increment_dispatcher":
            case "increment_dispatcher": {
                java.util.Map<String, Object> idOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> idStructured = new java.util.LinkedHashMap<>();
                de.augmentia.qoc.workflowrunner.factory.incrementdispatcher.IncrementDispatcher id =
                    new de.augmentia.qoc.workflowrunner.factory.incrementdispatcher.IncrementDispatcher();
                de.augmentia.qoc.workflowrunner.factory.incrementdispatcher.IncrementDispatcher.Result idResult = id.dispatch(idOpts);
                idStructured.put("status", idResult.status());
                idStructured.put("outcome", idResult.outcome());
                idStructured.put("increment_id", idResult.activeIncrementId());
                ctx.setNodeOutput(node.id(), idStructured);
                de.augmentia.qoc.workflowrunner.model.GlobalStatus idGs = "ALL_COMPLETED".equals(idResult.outcome())
                    ? de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS
                    : de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES;
                return new de.augmentia.qoc.workflowrunner.runner.NodeResult(idResult.outcome(), idStructured, null,
                    de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                    de.augmentia.oc.engine.core.model.TokenCount.zero(), idGs, null, "");
            }
            case "node_recovery_applier":
            case "recovery_applier":
                java.util.Map<String, Object> raOpts = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.mcpOptions(node, input, ctx);
                java.util.Map<String, Object> raStructured = new java.util.LinkedHashMap<>();
                try {
                    Object parsed = de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper.tryParseJson(input);
                    java.util.Map<String, Object> inputData = parsed instanceof java.util.Map<?, ?> m
                        ? new java.util.LinkedHashMap<>((java.util.Map<String, Object>) m) : new java.util.LinkedHashMap<>();
                    inputData.putAll(raOpts);
                    int maxRec = 2;
                    Object mr = raOpts.get("max_recoveries");
                    if (mr instanceof Number n) maxRec = n.intValue();
                    de.augmentia.qoc.workflowrunner.factory.recovery.RecoveryApplier.Result result =
                        new de.augmentia.qoc.workflowrunner.factory.recovery.RecoveryApplier().apply(inputData, maxRec);
                    raStructured.put("status", result.status());
                    raStructured.put("outcome", result.outcome());
                    raStructured.put("recovery_count", result.recoveryCount());
                    raStructured.put("target_node", result.targetNode());
                    raStructured.put("mutated_increments", result.mutatedIncrements());
                    raStructured.put("deferred_requirements", result.deferredRequirements());
                    raStructured.put("rationale", result.rationale());
                    ctx.setState("recovery_count", result.recoveryCount());
                    ctx.setNodeOutput(node.id(), raStructured);
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus gs = "NEEDS_HUMAN".equals(result.outcome())
                        ? de.augmentia.qoc.workflowrunner.model.GlobalStatus.AWAITING_APPROVAL
                        : de.augmentia.qoc.workflowrunner.model.GlobalStatus.SUCCESS_WITH_CHANGES;
                    return new de.augmentia.qoc.workflowrunner.runner.NodeResult(result.outcome(), raStructured, null,
                        de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.COMPLETED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(), gs, null, "");
                } catch (RuntimeException e) {
                    raStructured.put("status", "FAILED");
                    raStructured.put("outcome", "UNRECOVERABLE");
                    raStructured.put("rationale", e.getMessage());
                    ctx.setNodeOutput(node.id(), raStructured);
                    return new de.augmentia.qoc.workflowrunner.runner.NodeResult("UNRECOVERABLE", raStructured, null,
                        de.augmentia.qoc.workflowrunner.runner.NodeResult.Status.FAILED, null, null,
                        de.augmentia.oc.engine.core.model.TokenCount.zero(),
                        de.augmentia.qoc.workflowrunner.model.GlobalStatus.RETRYABLE_FAILURE, null, "RECOVERY_FAILED");
                }
            case "node_gate_test_integrity":
            case "gate_test_integrity":
                return new de.augmentia.qoc.workflowrunner.factory.gate.GateTestIntegrity().handle(node, def, ctx, input);
            case "node_gate_compile_and_unit":
            case "gate_compile_and_unit":
                return new de.augmentia.qoc.workflowrunner.factory.gate.GateCompileAndUnit().handle(node, def, ctx, input);
            case "node_gate_persistence_and_integration":
            case "gate_persistence_and_integration":
                return new de.augmentia.qoc.workflowrunner.factory.gate.GatePersistenceAndIntegration().handle(node, def, ctx, input);
            case "node_gate_contract_compatibility":
            case "gate_contract_compatibility":
                return new de.augmentia.qoc.workflowrunner.factory.gate.GateContractCompatibility().handle(node, def, ctx, input);
            case "node_gate_architecture_and_quality":
            case "gate_architecture_and_quality":
                return new de.augmentia.qoc.workflowrunner.factory.gate.GateArchitectureAndQuality().handle(node, def, ctx, input);
            case "node_gate_security_supply_chain":
            case "gate_security_supply_chain":
                return new de.augmentia.qoc.workflowrunner.factory.gate.GateSecuritySupplyChain().handle(node, def, ctx, input);
            case "node_policy_risk_classifier":
            case "policy_risk_classifier":
                return new de.augmentia.qoc.workflowrunner.factory.governance.PolicyRiskClassifier().handle(node, def, ctx, input);
            case "node_audit_logger_and_pr_creator":
            case "audit_logger_and_pr_creator":
                return new de.augmentia.qoc.workflowrunner.factory.delivery.AuditLoggerAndPrCreator().handle(node, def, ctx, input);
            case "node_telemetry_collector":
            case "telemetry_collector":
                return new de.augmentia.qoc.workflowrunner.factory.delivery.TelemetryCollector().handle(node, def, ctx, input);
            default:
                return null;
        }
    }
}