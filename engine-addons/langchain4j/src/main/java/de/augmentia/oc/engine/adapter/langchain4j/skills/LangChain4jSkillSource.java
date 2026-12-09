package de.augmentia.oc.engine.adapter.langchain4j.skills;

import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SkillDescriptor;
import de.augmentia.oc.engine.core.model.SkillResourceRef;
import de.augmentia.oc.engine.core.port.world.SkillSource;

import dev.langchain4j.skills.ClassPathSkillLoader;
import dev.langchain4j.skills.FileSystemSkillLoader;
import dev.langchain4j.skills.Skill;
import dev.langchain4j.skills.SkillResource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * QOC {@link SkillSource} over LangChain4j skill loading (classpath and file
 * system). QOC remains the owner of selection, ranking and visibility; this
 * adapter only lists and loads.
 */
public final class LangChain4jSkillSource implements SkillSource {

    private final List<Skill> skills;

    public LangChain4jSkillSource(List<Skill> skills) {
        this.skills = skills == null ? List.of() : List.copyOf(skills);
    }

    public static LangChain4jSkillSource fromDirectory(Path directory) {
        if (directory == null) throw new IllegalArgumentException("directory must not be null");
        return new LangChain4jSkillSource(List.copyOf(FileSystemSkillLoader.loadSkills(directory)));
    }

    public static LangChain4jSkillSource fromClasspath(String path) {
        if (path == null || path.isBlank()) throw new IllegalArgumentException("path must not be blank");
        return new LangChain4jSkillSource(ClassPathSkillLoader.loadSkills(path));
    }

    @Override
    public List<SkillDescriptor> list() {
        List<SkillDescriptor> descriptors = new ArrayList<>();
        for (Skill skill : skills) descriptors.add(toDescriptor(skill));
        return List.copyOf(descriptors);
    }

    @Override
    public Option<SkillDescriptor> get(String name) {
        if (name == null) return Option.none();
        for (Skill skill : skills) {
            if (name.equals(skill.name())) return Option.some(toDescriptor(skill));
        }
        return Option.none();
    }

    @Override
    public List<SkillResourceRef> resources(String name) {
        if (name == null) return List.of();
        return skills.stream().filter(skill -> name.equals(skill.name()))
                .findFirst()
                .map(skill -> skill.resources().stream()
                        .map(resource -> new SkillResourceRef(resource.relativePath(), resource.content()))
                        .toList())
                .orElseGet(List::of);
    }

    private static SkillDescriptor toDescriptor(Skill skill) {
        return new SkillDescriptor(skill.name(), skill.description(), skill.content(), Option.none());
    }

    /** Exposes the underlying LC skills for tool scoping. */
    public List<Skill> skills() {
        return skills;
    }

    /** Convenience: maps one LC resource to the QOC view. */
    public static SkillResourceRef toResourceRef(SkillResource resource) {
        return new SkillResourceRef(resource.relativePath(), resource.content());
    }
}
