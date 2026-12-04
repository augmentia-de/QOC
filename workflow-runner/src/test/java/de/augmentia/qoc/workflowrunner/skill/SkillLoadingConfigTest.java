package de.augmentia.qoc.workflowrunner.skill;

import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.runtime.skill.AgentSkillPolicy;
import de.augmentia.oc.engine.runtime.skill.Skill;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.runtime.skill.SkillParser;
import de.augmentia.oc.engine.runtime.skill.SkillSelection;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.store.WorkflowJson;
import de.augmentia.qoc.workflowrunner.validation.GraphCompiler;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Guards the qoc-config demo that proves skill loading through a custom agent
 * and a two-step workflow: an autonomous selector picks relevant skills from
 * the catalog, then the proof agent loads the deterministic proof skill.
 * It validates the config files directly, without requiring a running provider.
 */
class SkillLoadingConfigTest {

    private static final String PROOF = "QOC-SKILL-PROOF-7F3A9C-2026";

    @Test
    void skillAgentsAndWorkflowAreWiredForProofLoading() throws Exception {
        Path config = configRoot();

        Path skillFile = config.resolve("skills/skill-loading-proof/SKILL.md");
        Result<Skill> parsed = new SkillParser().parse(skillFile, Files.readString(skillFile));
        assertTrue(parsed instanceof Result.Ok<Skill>, "skill must parse: " + parsed);
        Skill skill = ((Result.Ok<Skill>) parsed).value();
        assertEquals("skill-loading-proof", skill.id().value());
        assertTrue(skill.body().contains(PROOF), "skill body must contain the proof token");

        Path proofAgentFile = config.resolve("agents/agent_skill_loading_proof.json");
        WorkflowDefinition.Agent proofAgent = WorkflowJson.mapper()
                .readValue(proofAgentFile.toFile(), WorkflowDefinition.Agent.class);
        assertNotNull(proofAgent);
        assertTrue(proofAgent.skills().fixed().contains("skill-loading-proof"),
                "agent must select the skill: " + proofAgent.skills());
        assertTrue(proofAgent.tools().stream().anyMatch("skill"::equalsIgnoreCase),
                "agent must be allowed to call the skill tool: " + proofAgent.tools());

        Path selectorFile = config.resolve("agents/agent_autonomous_skill_selector.json");
        WorkflowDefinition.Agent selector = WorkflowJson.mapper()
                .readValue(selectorFile.toFile(), WorkflowDefinition.Agent.class);
        assertNotNull(selector);
        assertNotNull(selector.skills(), "selector must declare a skill policy");
        assertTrue(selector.skills().enabled(), "selector skill policy must be enabled");
        assertEquals(AgentSkillPolicy.Mode.NONE, selector.skills().mode(),
                "selector must not preload skills into the prompt");
        assertTrue(selector.skills().allow().isEmpty(),
                "selector must see the full catalog: " + selector.skills());
        assertTrue(selector.tools().stream().anyMatch("skill"::equalsIgnoreCase),
                "selector must be allowed to load a skill: " + selector.tools());
        assertTrue(selector.tools().stream().anyMatch("skill_list"::equalsIgnoreCase),
                "selector must be allowed to discover skills: " + selector.tools());
        assertTrue(selector.systemPrompt().contains("skill_list"),
                "selector prompt must instruct skill discovery");
        assertTrue(selector.systemPrompt().contains("SKILLS_SELECTED"),
                "selector prompt must require an explicit selection report");

        Path workflowFile = config.resolve("workflows/wf_skill_loading_proof.json");
        WorkflowDefinition workflow = WorkflowJson.read(Files.readString(workflowFile));
        assertEquals("wf_skill_loading_proof", workflow.id());
        assertEquals(List.of("start", "agent", "agent", "end"),
                workflow.nodes().stream().map(WorkflowDefinition.Node::type).toList());
        assertEquals(3, workflow.edges().size());
        assertEquals(List.of("agent_autonomous_skill_selector", "agent_skill_loading_proof"),
                workflow.nodes().stream()
                        .filter(node -> "agent".equals(node.type()))
                        .map(node -> node.data().agentRef())
                        .toList(),
                "selector must run before the proof agent");
        assertTrue(workflow.edges().stream().anyMatch(edge ->
                        "n_autonomous_skill_selector".equals(edge.source())
                                && "n_skill_loading_proof".equals(edge.target())),
                "selector must hand over to the proof agent");

        GraphCompiler.ValidationResult validation =
                GraphCompiler.validateForExecution(workflow, Set.of(proofAgent.id(), selector.id()));
        assertTrue(validation.valid(), "workflow must be executable: " + validation.errors());

        SkillCatalog catalog = SkillCatalog.of(List.of(skill));
        String skillBlock = catalog.instructions(List.of(), SkillSelection.core(proofAgent.skills().fixed(), 0));
        assertTrue(skillBlock.contains("<id>skill-loading-proof</id>"),
                "agent selection must render the skill in the system prompt: " + skillBlock);
        assertTrue(catalog.content(skill).contains(PROOF),
                "loading the skill must expose the proof token");
    }

    @Test
    void allQocConfigSkillsParseWithinTheConfiguredLimits() throws Exception {
        Path skillsDir = configRoot().resolve("skills");
        assumeTrue(Files.isDirectory(skillsDir), "qoc-config/skills not found");

        SkillParser parser = new SkillParser();
        List<String> ids = new ArrayList<>();
        Map<String, String> failures = new LinkedHashMap<>();
        List<Path> skillDirs;
        try (Stream<Path> stream = Files.list(skillsDir)) {
            skillDirs = stream.filter(Files::isDirectory).sorted().toList();
        }
        for (Path dir : skillDirs) {
            Path file = dir.resolve("SKILL.md");
            if (!Files.isRegularFile(file)) continue;
            Result<Skill> result = parser.parse(file, Files.readString(file));
            if (result instanceof Result.Ok<Skill> ok) {
                ids.add(ok.value().id().value());
            } else if (result instanceof Result.Err<Skill> error) {
                failures.put(dir.getFileName().toString(),
                        error.error().path() + ": " + error.error().message());
            }
        }

        assertTrue(failures.isEmpty(),
                "all qoc-config skills must parse: " + failures);
        assertTrue(ids.containsAll(List.of(
                        "java-design-patterns",
                        "java-object-oriented-design",
                        "java-testing-strategies")),
                "expected demo skills are missing: " + ids);
    }

    private static Path configRoot() {
        for (String candidate : List.of("../../qoc-config", "qoc-config", "/data/qoc-config")) {
            Path path = Path.of(candidate);
            if (Files.isDirectory(path.resolve("skills"))) return path;
        }
        throw new IllegalStateException("qoc-config directory not found");
    }
}
