package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.runtime.skill.SkillParser;
import de.augmentia.oc.engine.runtime.skill.SkillScanner;
import de.augmentia.oc.engine.runtime.tool.skill.SkillTool;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;
import java.nio.file.Files;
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
        if (engine.skillsLoadWorkspace) {
            skillRoots.add(context.workspacePath().resolve("skill"));
            skillRoots.add(context.workspacePath().resolve("skills"));
            skillRoots.add(context.workspacePath().resolve(".opencode").resolve("skills"));
        }
        if (engine.skillsLoadGlobal) {
            skillRoots.add(Path.of(System.getProperty("user.home", "."),
                    ".config", "opencode", "skills"));
        }
        if (engine.skillsLoadQocConfig) {
            String qocDir = engine.qocConfigDirProperty.orElse("").trim();
            if (qocDir.isBlank()) {
                Path candidate = context.workspacePath().resolveSibling("qoc-config");
                if (Files.isDirectory(candidate)) qocDir = candidate.toString();
            }
            if (!qocDir.isBlank()) {
                Path root = Path.of(qocDir).toAbsolutePath().normalize();
                skillRoots.add(root.resolve("skills"));
                skillRoots.add(root.resolve(".opencode").resolve("skills"));
            }
        }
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

        registry.register(SkillTool.definition(skillCatalog));
        registry.register(SkillTool.listDefinition(skillCatalog));
    }
}
