package de.augmentia.oc.engine.core.model;

/** One file of a skill (for example a script or reference document). */
public record SkillResourceRef(String relativePath, String content) {

    public SkillResourceRef {
        if (relativePath == null) relativePath = "";
        if (content == null) content = "";
    }
}
