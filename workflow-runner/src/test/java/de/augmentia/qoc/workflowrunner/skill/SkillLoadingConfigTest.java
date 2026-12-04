package de.augmentia.qoc.workflowrunner.skill;

import de.augmentia.oc.engine.core.json.Result;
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
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the qoc-config demo that proves skill loading through a custom agent
 * and a one-step workflow. It validates the config files directly, without
 * requiring a running provider.
 */
class SkillLoadingConfigTest {

    private static final String PROOF = "QOC-SKILL-PROOF-7F3A9C-2026";

    @Test
    void skillAgentAndWorkflowAreWiredForProofLoading() throws Exception {
        Path config = configRoot();

        Path skillFile = config.resolve("skills/skill-loading-proof/SKILL.md");
        Result<Skill> parsed = new SkillParser().parse(skillFile, Files.readString(skillFile));
        assertTrue(parsed instanceof Result.Ok<Skill>, "skill must parse: " + parsed);
        Skill skill = ((Result.Ok<Skill>) parsed).value();
        assertEquals("skill-loading-proof", skill.id().value());
        assertTrue(skill.body().contains(PROOF), "skill body must contain the proof token");

        Path agentFile = config.resolve("agents/agent_skill_loading_proof.json");
        WorkflowDefinition.Agent agent = WorkflowJson.mapper()
                .readValue(agentFile.toFile(), WorkflowDefinition.Agent.class);
        assertNotNull(agent);
        assertTrue(agent.skills().fixed().contains("skill-loading-proof"),
                "agent must select the skill: " + agent.skills());
        assertTrue(agent.tools().stream().anyMatch("skill"::equalsIgnoreCase),
                "agent must be allowed to call the skill tool: " + agent.tools());

        Path workflowFile = config.resolve("workflows/wf_skill_loading_proof.json");
        WorkflowDefinition workflow = WorkflowJson.read(Files.readString(workflowFile));
        assertEquals("wf_skill_loading_proof", workflow.id());
        assertEquals(List.of("start", "agent", "end"),
                workflow.nodes().stream().map(WorkflowDefinition.Node::type).toList());
        assertEquals(2, workflow.edges().size());
        assertTrue(workflow.nodes().stream().anyMatch(node ->
                        "agent_skill_loading_proof".equals(node.data().agentRef())),
                "workflow must reference the custom agent");

        GraphCompiler.ValidationResult validation =
                GraphCompiler.validateForExecution(workflow, Set.of(agent.id()));
        assertTrue(validation.valid(), "workflow must be executable: " + validation.errors());

        SkillCatalog catalog = SkillCatalog.of(List.of(skill));
        String skillBlock = catalog.instructions(List.of(), SkillSelection.core(agent.skills().fixed(), 0));
        assertTrue(skillBlock.contains("<id>skill-loading-proof</id>"),
                "agent selection must render the skill in the system prompt: " + skillBlock);
        assertTrue(catalog.content(skill).contains(PROOF),
                "loading the skill must expose the proof token");
    }

    private static Path configRoot() {
        for (String candidate : List.of("../../qoc-config", "qoc-config", "/data/qoc-config")) {
            Path path = Path.of(candidate);
            if (Files.isDirectory(path.resolve("skills"))) return path;
        }
        throw new IllegalStateException("qoc-config directory not found");
    }
}
