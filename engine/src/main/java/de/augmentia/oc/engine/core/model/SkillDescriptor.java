package de.augmentia.oc.engine.core.model;

/** Neutral view of one skill for the optional {@code SkillSource} port. */
public record SkillDescriptor(String name, String description, String content, Option<String> root) {

    public SkillDescriptor {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (description == null) description = "";
        if (content == null) content = "";
        if (root == null) root = Option.none();
    }
}
