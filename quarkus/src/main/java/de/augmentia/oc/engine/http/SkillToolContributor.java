package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.AgentId;
import de.augmentia.oc.engine.core.model.Rule;
import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.runtime.skill.SkillParser;
import de.augmentia.oc.engine.runtime.skill.SkillScanner;
import de.augmentia.oc.engine.runtime.tool.skill.SkillTool;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
@IfBuildProperty(name = "engine.addon.skills.enabled", stringValue = "true", enableIfMissing = true)
public class SkillToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        Engine engine = context.engine();
        if (engine.config == null || !engine.config.skillsEnabled()) {
            engine.skillCatalog = SkillCatalog.empty();
            return;
        }

        List<Path> skillRoots = new ArrayList<>();
        skillRoots.add(context.workspacePath().resolve("skill"));
        skillRoots.add(context.workspacePath().resolve("skills"));
        skillRoots.add(context.workspacePath().resolve(".opencode").resolve("skills"));
        for (String configured : engine.config.skillPaths()) {
            Path path = Path.of(configured);
            skillRoots.add(path.isAbsolute() ? path : context.workspacePath().resolve(path));
        }
        SkillCatalog skillCatalog = SkillCatalog.of(
                new SkillScanner(context.fileSystem()).loadRoots(skillRoots, new SkillParser()),
                engine.config.skillAllow(), engine.config.skillDeny(), engine.config.skillMax());
        engine.skillCatalog = skillCatalog;
        if (!skillCatalog.all().isEmpty()) {
            Engine.LOG.infof("loaded %d skill(s): %s", skillCatalog.all().size(),
                    skillCatalog.all().stream().map(skill -> skill.id().value()).toList());
        }

        java.util.function.Function<AgentId, List<Rule>> skillRules = agentId -> {
            String agentName = engine.agentCatalogue.nameOf(agentId);
            EngineConfig.AgentConfig cfg = agentName == null ? null : engine.agentCatalogue.config(agentName);
            return engine.agentProfile(agentId, agentName, cfg).permissions();
        };
        registry.register(SkillTool.definition(skillCatalog, skillRules));
        registry.register(SkillTool.listDefinition(skillCatalog, skillRules));
    }
}
