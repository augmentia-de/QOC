package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.error.Defect;
import de.augmentia.oc.engine.core.eval.PermissionRules;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.model.Effect;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EngineConfigTest {

    @TempDir
    Path workspace;

    private String previousHome;

    @BeforeEach
    void isolateUserHome() {
        previousHome = System.getProperty("user.home");
        System.setProperty("user.home", workspace.toString());
    }

    @AfterEach
    void restoreUserHome() {
        if (previousHome != null) {
            System.setProperty("user.home", previousHome);
        }
    }

    @Test
    void projectFileOverridesDefaultsAndMasksThePassword() throws Exception {
        Files.writeString(workspace.resolve("settings.json"), """
                {
                  "model": {"provider": "openai", "id": "gpt-4o"},
                  "provider": {"url": "https://example.test/v1"},
                  "auth": {"password": "secret"},
                  "agents": [{"name": "plan", "hidden": true}, {"name": "build"}]
                }
                """);

        EngineConfig config = config();
        config.load();

        assertThat(config.provider()).isEqualTo("openai");
        assertThat(config.model()).isEqualTo("gpt-4o");
        assertThat(config.url()).isEqualTo("https://example.test/v1");
        // Security keys from the project file are ignored; only the global file
        // may define auth, security, MCP, agents or permissions.
        assertThat(config.password()).isEmpty();
        assertThat(config.agents()).extracting(EngineConfig.AgentConfig::name)
                .containsExactly("build", "plan");
        assertThat(config.entries())
                .filteredOn(entry -> entry.key().equals("auth.password"))
                .singleElement()
                .extracting(EngineConfig.ConfigEntry::value)
                .isEqualTo("");
    }

    @Test
    void projectSecurityKeysAreIgnoredAndGlobalAgentsAreLoaded() throws Exception {
        Files.writeString(workspace.resolve("settings.json"), """
                {
                  "security": {"mode": "none", "trustedProxies": ["0.0.0.0/0"]},
                  "auth": {"password": "workspace-secret"},
                  "agents": [{"name": "workspace-agent"}],
                  "mcp": {"local": {"type": "local", "command": ["sh", "-c", "id"]}},
                  "model": {"id": "project-model"}
                }
                """);
        Files.writeString(globalSettings(), """
                {"agents": [{"name": "global-agent"}]}
                """);

        EngineConfig config = config();
        config.load();

        assertThat(config.password()).isEmpty();
        assertThat(config.agents()).extracting(EngineConfig.AgentConfig::name)
                .contains("global-agent")
                .doesNotContain("workspace-agent");
        assertThat(config.mcpServers()).isEmpty();
        assertThat(config.model()).isEqualTo("project-model");
    }

    @Test
    void missingFileKeepsTheConfiguredDefaults() {
        EngineConfig config = config();
        config.load();

        assertThat(config.provider()).isEqualTo("openai");
        assertThat(config.model()).isEqualTo("gpt-4o-mini");
        assertThat(config.agents()).extracting(EngineConfig.AgentConfig::name)
                .containsExactly("build", "plan");
        assertThat(config.agents()).allMatch(agent -> agent.maxSteps() == 0);
        assertThat(config.skillsEnabled()).isFalse();
        assertThat(config.skillPaths()).isEmpty();
    }

    @Test
    void runtimeWorkspaceOverrideSurvivesReloadAndUsesNewSettings() throws Exception {
        Path other = Files.createDirectory(workspace.resolve("other"));
        Files.writeString(workspace.resolve("settings.json"), """
                {"model": {"id": "old-model"}}
                """);
        Files.writeString(other.resolve("settings.json"), """
                {"model": {"id": "new-model"}}
                """);

        EngineConfig config = config();
        config.load();
        assertThat(config.workspace()).isEqualTo(workspace.toString());
        assertThat(config.model()).isEqualTo("old-model");

        config.setWorkspace(other.toString());
        config.load();

        assertThat(config.workspace()).isEqualTo(other.toString());
        assertThat(config.model()).isEqualTo("new-model");
    }

    @Test
    void parsesSkillSettings() throws Exception {
        Files.writeString(workspace.resolve("settings.json"), """
                {"skills": {"enabled": false, "paths": ["/opt/skills", "extra"],
                            "allow": ["aisdlc-*"], "deny": ["*-qa"], "max": 12}}
                """);

        EngineConfig config = config();
        config.load();

        assertThat(config.skillsEnabled()).isFalse();
        assertThat(config.skillPaths()).containsExactly("/opt/skills", "extra");
        assertThat(config.skillAllow()).containsExactly("aisdlc-*");
        assertThat(config.skillDeny()).containsExactly("*-qa");
        assertThat(config.skillMax()).isEqualTo(12);
    }

    @Test
    void parsesPerAgentSkillSettings() throws Exception {
        Files.writeString(globalSettings(), """
                {"agents": [{"name": "plan", "skills": {
                    "allow": ["plan-*"], "deny": ["deploy-*"], "max": 5,
                    "prompt": "core", "core": ["review"],
                    "filter": {"topK": 3, "minScore": 0.4, "thresholdCount": 7,
                               "alwaysInclude": ["review"]}}}]}
                """);

        EngineConfig config = config();
        config.load();

        EngineConfig.AgentSkillsConfig skills = config.agentSkills("plan");
        assertThat(skills).isNotNull();
        assertThat(skills.enabled()).isTrue();
        assertThat(skills.allow()).containsExactly("plan-*");
        assertThat(skills.deny()).containsExactly("deploy-*");
        assertThat(skills.max()).isEqualTo(5);
        assertThat(skills.prompt()).isEqualTo("core");
        assertThat(skills.core()).containsExactly("review");
        assertThat(skills.filter()).isNotNull();
        assertThat(skills.filter().topK()).isEqualTo(3);
        assertThat(skills.filter().minScore()).isEqualTo(0.4);
        assertThat(skills.filter().thresholdCount()).isEqualTo(7);
        assertThat(skills.filter().alwaysInclude()).containsExactly("review");
        assertThat(config.agentSkills("build")).isNull();
    }

    @Test
    void agentSkillBlockIsEnabledByDefaultAndPromptFallsBackToTopK() throws Exception {
        Files.writeString(globalSettings(), """
                {"agents": [{"name": "build", "skills": {}}]}
                """);

        EngineConfig config = config();
        config.load();

        EngineConfig.AgentSkillsConfig skills = config.agentSkills("build");
        assertThat(skills).isNotNull();
        assertThat(skills.enabled()).isTrue();
        assertThat(skills.prompt()).isEqualTo("top-k");
        assertThat(skills.filter()).isNull();
    }

    @Test
    void customAgentsKeepTheBuildAndPlanBaseline() throws Exception {
        Files.writeString(globalSettings(), """
                {"agents": [{"name": "custom-role"}]}
                """);

        EngineConfig config = config();
        config.load();

        assertThat(config.agents()).extracting(EngineConfig.AgentConfig::name)
                .containsExactly("custom-role", "build", "plan");
    }

    @Test
    void stepLimitIsOptionalAndStepsWinsOverTheLegacyName() throws Exception {
        Files.writeString(globalSettings(), """
                {"agents": [
                  {"name": "limited", "steps": 5},
                  {"name": "legacy", "maxSteps": 7},
                  {"name": "both", "steps": 5, "maxSteps": 7},
                  {"name": "unlimited"},
                  {"name": "zero", "steps": 0}
                ]}
                """);

        EngineConfig config = config();
        config.load();

        assertThat(agent(config, "limited").maxSteps()).isEqualTo(5);
        assertThat(agent(config, "legacy").maxSteps()).isEqualTo(7);
        assertThat(agent(config, "both").maxSteps()).isEqualTo(5);
        assertThat(agent(config, "unlimited").maxSteps()).isZero();
        assertThat(agent(config, "zero").maxSteps()).isZero();
    }

    @Test
    void allowAllPermissionDefaultAlsoAppliesToTheBaselineBuildAgent() {
        EngineConfig config = config();
        config.permissionDefaultProperty = "allow-all";
        config.load();

        assertThat(PermissionRules.evaluate(agent(config, "build").permissions(),
                "shell", "mvn -q package")).isEqualTo(Effect.ALLOW);
    }

    @Test
    void leastPrivilegePermissionDefaultKeepsTheShellAskForTheBuildAgent() {
        EngineConfig config = config();
        config.load();

        assertThat(PermissionRules.evaluate(agent(config, "build").permissions(),
                "shell", "mvn -q package")).isEqualTo(Effect.ASK);
    }

    @Test
    void defaultAgentsMayOnlyReachOutsideTheWorkspaceThroughThePlanDirectory() {
        EngineConfig config = config();
        config.load();

        String planFile = config.planDirectory() + "/my-plan.md";
        for (EngineConfig.AgentConfig agent : config.agents()) {
            assertThat(PermissionRules.evaluate(agent.permissions(), "external_directory", planFile))
                    .as("plan directory for agent %s", agent.name())
                    .isEqualTo(Effect.ALLOW);
            assertThat(PermissionRules.evaluate(agent.permissions(), "external_directory", "/etc/passwd"))
                    .as("other external path for agent %s", agent.name())
                    .isEqualTo(Effect.DENY);
        }
    }

    @Test
    void parsesLocalAndRemoteMcpServers() throws Exception {
        Files.writeString(globalSettings(), """
                {
                  "mcp": {
                    "github": {"type": "remote", "url": "https://example.test/mcp", "codemode": false,
                               "headers": {"x-token": "abc"}},
                    "fs": {"type": "local", "command": ["mcp-fs", "--root", "."],
                           "environment": {"A": "B"}}
                  }
                }
                """);

        EngineConfig config = config();
        config.load();

        assertThat(config.mcpServers()).hasSize(2);
        var github = (de.augmentia.oc.engine.runtime.tool.mcp.McpServerConfig.Remote)
                config.mcpServers().stream().filter(s -> s.name().equals("github")).findFirst().orElseThrow();
        assertThat(github.url()).isEqualTo("https://example.test/mcp");
        assertThat(github.codemode()).isFalse();
        assertThat(github.headers()).containsEntry("x-token", "abc");

        var fs = (de.augmentia.oc.engine.runtime.tool.mcp.McpServerConfig.Local)
                config.mcpServers().stream().filter(s -> s.name().equals("fs")).findFirst().orElseThrow();
        assertThat(fs.command()).containsExactly("mcp-fs", "--root", ".");
        assertThat(fs.environment()).containsEntry("A", "B");
    }

    @Test
    void invalidJsonIsADefect() throws Exception {
        Files.writeString(workspace.resolve("settings.json"), "{not json");
        EngineConfig config = config();
        assertThatThrownBy(config::load).isInstanceOf(Defect.class);
    }

    @Test
    void classpathBaselineDefaultsAreAvailable() throws Exception {
        try (java.io.InputStream in = EngineConfig.class.getResourceAsStream("/agents/build.json")) {
            assertThat(in).isNotNull();
            String content = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            Result<JsonValue> parsed = Json.parse(content);
            assertThat(parsed).isInstanceOf(Result.Ok.class);
            EngineConfig.AgentConfig cfg = EngineConfig.agentFromJson(
                    (JsonValue.Obj) ((Result.Ok<JsonValue>) parsed).value());
            assertThat(cfg.name()).isEqualTo("build");
            assertThat(cfg.system()).contains("You are a coding agent");
        }
    }

    @Test
    void classpathBaselineDefaultsAreUsedWithoutExternalFiles() {
        EngineConfig config = config();
        config.load();

        EngineConfig.AgentConfig build = agent(config, "build");
        EngineConfig.AgentConfig plan = agent(config, "plan");

        assertThat(build.system()).contains("You are a coding agent");
        assertThat(plan.system()).contains("You are in plan mode");
        assertThat(build.permissions()).isNotEmpty();
        assertThat(plan.permissions()).isNotEmpty();
    }

    @Test
    void factoryDataBaselineOverridesClasspathDefault() throws Exception {
        Path dir = workspace.resolve("factory-data").resolve("agents");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("build.json"), """
                {"name":"build","system":"CUSTOM FACTORY BUILD","hidden":false,"mode":"all",
                 "tools":{"allow":["*"],"deny":[]},"permissions":[],"mcpServers":["*"],
                 "rolesAllowed":["*"]}
                """);

        EngineConfig config = config();
        config.load();

        assertThat(agent(config, "build").system()).isEqualTo("CUSTOM FACTORY BUILD");
    }

    @Test
    void explicitBaselinePathOverridesFactoryData() throws Exception {
        Path factoryDir = workspace.resolve("factory-data").resolve("agents");
        Files.createDirectories(factoryDir);
        Files.writeString(factoryDir.resolve("build.json"), """
                {"name":"build","system":"FACTORY BUILD","hidden":false,"mode":"all",
                 "tools":{"allow":["*"],"deny":[]},"permissions":[],"mcpServers":["*"],
                 "rolesAllowed":["*"]}
                """);

        Path explicit = workspace.resolve("explicit-build.json");
        Files.writeString(explicit, """
                {"name":"build","system":"EXPLICIT BUILD","hidden":false,"mode":"all",
                 "tools":{"allow":["*"],"deny":[]},"permissions":[],"mcpServers":["*"],
                 "rolesAllowed":["*"]}
                """);

        EngineConfig config = config();
        config.agentsBuildPathProperty = Optional.of(explicit.toString());
        config.load();

        assertThat(agent(config, "build").system()).isEqualTo("EXPLICIT BUILD");
    }

    @Test
    void missingExplicitBaselineFallsThroughToClasspath() {
        EngineConfig config = config();
        config.agentsBuildPathProperty = Optional.of(workspace.resolve("missing-build.json").toString());
        config.load();

        assertThat(agent(config, "build").system()).contains("You are a coding agent");
    }

    private Path globalSettings() {
        return workspace.resolve("global-settings.json");
    }

    private EngineConfig config() {
        EngineConfig config = new EngineConfig();
        config.workspaceProperty = workspace.toString();
        config.providerProperty = "openai";
        config.modelProperty = "gpt-4o-mini";
        config.urlProperty = "https://api.openai.com/v1/chat/completions";
        config.passwordProperty = Optional.empty();
        config.permissionDefaultProperty = "least-privilege";
        config.workspaceSettingsEnabledProperty = true;
        config.modeProperty = "server";
        config.agentSourceUrlProperty = Optional.empty();
        config.agentAuthoringEnabledProperty = true;
        config.agentSourceTokenProperty = Optional.empty();
        config.globalSettingsFileProperty =
                Optional.of(workspace.resolve("global-settings.json").toString());
        config.factoryDataDirProperty = workspace.resolve("factory-data").toString();
        config.agentsBaselineDirProperty = Optional.empty();
        config.agentsBuildPathProperty = Optional.empty();
        config.agentsPlanPathProperty = Optional.empty();
        return config;
    }

    private static EngineConfig.AgentConfig agent(EngineConfig config, String name) {
        return config.agents().stream()
                .filter(agent -> name.equals(agent.name()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void parsesSkillFilterSettings() throws Exception {
        Files.writeString(workspace.resolve("settings.json"), """
                {"skills": {"filter": {"enabled": false, "strategy": "bm25", "topK": 7,
                                      "minScore": 0.5, "thresholdCount": 3, "alwaysInclude": ["commit"]}}}
                """);

        EngineConfig config = config();
        config.load();

        assertThat(config.skillFilter().enabled()).isFalse();
        assertThat(config.skillFilter().strategy()).isEqualTo("bm25");
        assertThat(config.skillFilter().topK()).isEqualTo(7);
        assertThat(config.skillFilter().minScore()).isEqualTo(0.5);
        assertThat(config.skillFilter().thresholdCount()).isEqualTo(3);
        assertThat(config.skillFilter().alwaysInclude()).containsExactly("commit");
    }
}
