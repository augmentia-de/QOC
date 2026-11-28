package de.augmentia.qoc.workflowrunner.factory.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import de.augmentia.qoc.workflowrunner.config.FactoryData;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Central factory quality-gate and risk-classification policy loaded from
 * {@code factory-policy.yaml} through the FactoryData fallback chain.
 */
public record FactoryPolicy(
        TestIntegrity testIntegrity,
        CodeQuality codeQuality,
        PersistenceGates persistenceGates,
        ContractGates contractGates,
        SecurityGates securityGates,
        RiskClassification riskClassification,
        Technology technology
) {
    public FactoryPolicy {
        if (technology == null) technology = Technology.defaults();
    }

    public record Technology(String name, String buildTool, List<String> buildFiles,
                             List<String> testSourceSets, String mainSourceSet, String langVersion,
                             String archunitTest, List<String> secretScanPaths,
                             Commands commands, GateToggles gates,
                             String templateId, String promptConstraints) {
        public Technology {
            buildFiles = buildFiles == null ? List.of() : List.copyOf(buildFiles);
            testSourceSets = testSourceSets == null ? List.of() : List.copyOf(testSourceSets);
            secretScanPaths = secretScanPaths == null ? List.of() : List.copyOf(secretScanPaths);
            if (commands == null) commands = new Commands("", "", "");
            if (gates == null) gates = new GateToggles(false, false);
            name = name == null ? "spring-boot-java" : name;
            buildTool = buildTool == null ? "maven" : buildTool;
            mainSourceSet = mainSourceSet == null ? "src/main/java" : mainSourceSet;
            langVersion = langVersion == null ? "21" : langVersion;
            archunitTest = archunitTest == null ? "ArchitectureTest" : archunitTest;
            templateId = templateId == null ? "spring-boot-service" : templateId;
            promptConstraints = promptConstraints == null ? "" : promptConstraints;
        }

        public record Commands(String test, String archunit, String migration) {}
        public record GateToggles(boolean requireFlyway, boolean runArchunit) {}

        public static Technology defaults() {
            return new Technology("spring-boot-java", "maven",
                    List.of("pom.xml"), List.of("src/test"), "src/main/java", "21",
                    "ArchitectureTest", List.of("src", "pom.xml", "application.properties"),
                    new Commands("mvn test", "mvn -q test -Dtest=ArchitectureTest",
                            "mvn -q flyway:migrate -Dflyway.dryRunOutput"),
                    new GateToggles(false, false), "spring-boot-service",
                    "This project uses Spring Boot, JPA, Flyway and Kafka. Follow the existing package layout.");
        }
    }

    public record TestIntegrity(boolean forbidDeletingExistingTests, boolean forbidNewDisabledAnnotations,
                                List<String> protectedBuildPaths, double minLineCoverageDelta) {
        public TestIntegrity {
            protectedBuildPaths = protectedBuildPaths == null ? List.of() : List.copyOf(protectedBuildPaths);
        }
    }

    public record CodeQuality(int maxDuplicateBlockLines, int maxNewDesignSmells, int maxNewImplementationSmells,
                              boolean forbidEmptyCatchBlocks, int maxMethodCyclomaticComplexity) {}

    public record PersistenceGates(boolean requireFlywayOrLiquibaseDryRun, List<String> forbidDestructiveSqlWithoutFlag,
                                   int maxQueriesPerSliceOperation) {
        public PersistenceGates {
            forbidDestructiveSqlWithoutFlag = forbidDestructiveSqlWithoutFlag == null ? List.of() : List.copyOf(forbidDestructiveSqlWithoutFlag);
        }
    }

    public record ContractGates(boolean openapiForbidBreakingChanges, String kafkaCompatibilityMode,
                                boolean requireDlqConfiguration) {}

    public record SecurityGates(double failOnCvssScoreGte, boolean forbidHardcodedSecrets, List<String> allowedLicenses) {
        public SecurityGates {
            allowedLicenses = allowedLicenses == null ? List.of() : List.copyOf(allowedLicenses);
        }
    }

    public record RiskClassification(List<String> highRiskTriggers, Map<String, List<String>> approvalRouting) {
        public RiskClassification {
            highRiskTriggers = highRiskTriggers == null ? List.of() : List.copyOf(highRiskTriggers);
            approvalRouting = approvalRouting == null ? Map.of() : Map.copyOf(approvalRouting);
        }
    }

    public static FactoryPolicy defaults() {
        return new FactoryPolicy(
                new TestIntegrity(true, true, List.of("pom.xml", "**/pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", "gradle/wrapper/**", "gradle/libs.versions.toml", ".mvn/wrapper/**", "src/test/**/archunit/**"), -0.5),
                new CodeQuality(5, 0, 2, true, 12),
                new PersistenceGates(true, List.of("DROP TABLE", "DROP COLUMN", "TRUNCATE"), 5),
                new ContractGates(true, "BACKWARD_TRANSITIVE", true),
                new SecurityGates(7.0, true, List.of("Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0")),
                new RiskClassification(List.of(), Map.of(
                        "LOW_RISK", List.of("auto-merge-or-batch-review"),
                        "MEDIUM_RISK", List.of("team-developer"),
                        "HIGH_RISK", List.of("senior-engineer", "domain-architect"))),
                Technology.defaults());
    }

    public static FactoryPolicy load(FactoryData data) {
        return load(data, null);
    }

    public static FactoryPolicy load(FactoryData data, String profileName) {
        // Try profile-specific file first
        if (profileName != null && !profileName.isBlank()) {
            Optional<InputStream> profileIn = data.open("profiles", profileName + ".yaml", null);
            if (profileIn.isPresent()) {
                try (InputStream stream = profileIn.get()) {
                    YAMLMapper mapper = new YAMLMapper();
                    JsonNode root = mapper.readTree(stream);
                    return parse(root);
                } catch (Exception ignored) {
                }
            }
        }
        // Fall back to factory-policy.yaml
        Optional<InputStream> in = data.open("policies", "factory-policy.yaml", "/policies/factory-policy.yaml");
        if (in.isEmpty()) return defaults();
        try (InputStream stream = in.get()) {
            YAMLMapper mapper = new YAMLMapper();
            JsonNode root = mapper.readTree(stream);
            return parse(root);
        } catch (Exception e) {
            return defaults();
        }
    }

    private static FactoryPolicy parse(JsonNode root) {
        FactoryPolicy d = defaults();
        try {
            JsonNode ti = root.path("test_integrity");
            TestIntegrity testIntegrity = new TestIntegrity(
                    ti.path("forbid_deleting_existing_tests").asBoolean(d.testIntegrity().forbidDeletingExistingTests()),
                    ti.path("forbid_new_disabled_annotations").asBoolean(d.testIntegrity().forbidNewDisabledAnnotations()),
                    readStringList(ti.path("protected_build_paths"), d.testIntegrity().protectedBuildPaths()),
                    ti.path("min_line_coverage_delta").asDouble(d.testIntegrity().minLineCoverageDelta()));
            JsonNode cq = root.path("code_quality");
            CodeQuality codeQuality = new CodeQuality(
                    cq.path("max_duplicate_block_lines").asInt(d.codeQuality().maxDuplicateBlockLines()),
                    cq.path("max_new_design_smells").asInt(d.codeQuality().maxNewDesignSmells()),
                    cq.path("max_new_implementation_smells").asInt(d.codeQuality().maxNewImplementationSmells()),
                    cq.path("forbid_empty_catch_blocks").asBoolean(d.codeQuality().forbidEmptyCatchBlocks()),
                    cq.path("max_method_cyclomatic_complexity").asInt(d.codeQuality().maxMethodCyclomaticComplexity()));
            JsonNode pg = root.path("persistence_gates");
            PersistenceGates persistenceGates = new PersistenceGates(
                    pg.path("require_flyway_or_liquibase_dry_run").asBoolean(d.persistenceGates().requireFlywayOrLiquibaseDryRun()),
                    readStringList(pg.path("forbid_destructive_sql_without_flag"), d.persistenceGates().forbidDestructiveSqlWithoutFlag()),
                    pg.path("max_queries_per_slice_operation").asInt(d.persistenceGates().maxQueriesPerSliceOperation()));
            JsonNode cg = root.path("contract_gates");
            ContractGates contractGates = new ContractGates(
                    cg.path("openapi").path("forbid_breaking_changes").asBoolean(d.contractGates().openapiForbidBreakingChanges()),
                    cg.path("kafka_schemas").path("compatibility_mode").asText(d.contractGates().kafkaCompatibilityMode()),
                    cg.path("kafka_schemas").path("require_dlq_configuration").asBoolean(d.contractGates().requireDlqConfiguration()));
            JsonNode sg = root.path("security_gates");
            SecurityGates securityGates = new SecurityGates(
                    sg.path("fail_on_cvss_score_gte").asDouble(d.securityGates().failOnCvssScoreGte()),
                    sg.path("forbid_hardcoded_secrets").asBoolean(d.securityGates().forbidHardcodedSecrets()),
                    readStringList(sg.path("allowed_licenses"), d.securityGates().allowedLicenses()));
            JsonNode rc = root.path("risk_classification");
            List<String> triggers = new ArrayList<>();
            if (rc.path("high_risk_triggers").isArray()) {
                for (JsonNode t : rc.path("high_risk_triggers")) {
                    triggers.add(t.toString());
                }
            }
            if (triggers.isEmpty()) triggers = d.riskClassification().highRiskTriggers();
            Map<String, List<String>> routing = new java.util.LinkedHashMap<>(d.riskClassification().approvalRouting());
            JsonNode ar = rc.path("approval_routing");
            if (ar.isObject()) {
                ar.fields().forEachRemaining(e -> {
                    List<String> vals = new ArrayList<>();
                    if (e.getValue().isArray()) for (JsonNode n : e.getValue()) vals.add(n.asText());
                    routing.put(e.getKey(), vals);
                });
            }
            RiskClassification riskClassification = new RiskClassification(triggers, routing);

            // Technology profile
            JsonNode tech = root.path("technology");
            Technology technology = d.technology();
            if (tech.isObject()) {
                Technology.Commands commands = new Technology.Commands(
                        tech.path("commands").path("test").asText(technology.commands().test()),
                        tech.path("commands").path("archunit").asText(technology.commands().archunit()),
                        tech.path("commands").path("migration").asText(technology.commands().migration()));
                Technology.GateToggles gates = new Technology.GateToggles(
                        tech.path("gates").path("require_flyway").asBoolean(technology.gates().requireFlyway()),
                        tech.path("gates").path("run_archunit").asBoolean(technology.gates().runArchunit()));
                technology = new Technology(
                        tech.path("name").asText(technology.name()),
                        tech.path("build_tool").asText(technology.buildTool()),
                        readStringList(tech.path("build_files"), technology.buildFiles()),
                        readStringList(tech.path("test_source_sets"), technology.testSourceSets()),
                        tech.path("main_source_set").asText(technology.mainSourceSet()),
                        tech.path("lang_version").asText(technology.langVersion()),
                        tech.path("archunit_test").asText(technology.archunitTest()),
                        readStringList(tech.path("secret_scan_paths"), technology.secretScanPaths()),
                        commands, gates,
                        tech.path("template_id").asText(technology.templateId()),
                        tech.path("prompt_constraints").asText(technology.promptConstraints()));
            }
            return new FactoryPolicy(testIntegrity, codeQuality, persistenceGates, contractGates, securityGates, riskClassification, technology);
        } catch (Exception e) {
            return d;
        }
    }

    private static List<String> readStringList(JsonNode node, List<String> fallback) {
        if (node == null || !node.isArray()) return fallback;
        List<String> out = new ArrayList<>();
        for (JsonNode n : node) out.add(n.asText());
        return out;
    }
}

