package de.augmentia.oc.engine.runtime;

import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.runtime.skill.Skill;
import de.augmentia.oc.engine.runtime.skill.SkillParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class SkillParserTest {

    private final SkillParser parser = new SkillParser();

    @Test
    void parsesNameDescriptionAndBody() {
        Result<Skill> result = parser.parse(Path.of("/work/skills/commit/SKILL.md"), """
                ---
                name: Commit
                description: Use when the user asks to commit.
                ---
                # Commit
                1. Read the diff.
                """);

        assertThat(result).isInstanceOf(Result.Ok.class);
        Skill skill = result.valueOrNull();
        assertThat(skill.id().value()).isEqualTo("commit");
        assertThat(skill.name()).isEqualTo("Commit");
        assertThat(skill.description()).isEqualTo("Use when the user asks to commit.");
        assertThat(skill.body()).startsWith("# Commit");
        assertThat(skill.listed()).isTrue();
        assertThat(skill.autoinvoke()).isTrue();
    }

    @Test
    void missingDescriptionMakesTheSkillLoadableButUnlisted() {
        Skill skill = parse("flat.md", """
                ---
                name: Flat
                ---
                body
                """);
        assertThat(skill.id().value()).isEqualTo("flat");
        assertThat(skill.description()).isEmpty();
        assertThat(skill.listed()).isFalse();
    }

    @Test
    void disableModelInvocationHidesTheSkill() {
        Skill skill = parse("hidden.md", """
                ---
                description: hidden
                disable-model-invocation: true
                ---
                body
                """);
        assertThat(skill.autoinvoke()).isFalse();
        assertThat(skill.listed()).isFalse();
    }

    @Test
    void metadataAutoinvokeFalseHidesTheSkill() {
        Skill skill = parse("hidden.md", """
                ---
                description: hidden
                metadata:
                  opencode/autoinvoke: false
                ---
                body
                """);
        assertThat(skill.autoinvoke()).isFalse();
        assertThat(skill.listed()).isFalse();
    }

    @Test
    void quotedValuesAreUnquoted() {
        Skill skill = parse("quoted.md", """
                ---
                name: "Quoted name"
                description: 'Quoted description'
                ---
                body
                """);
        assertThat(skill.name()).isEqualTo("Quoted name");
        assertThat(skill.description()).isEqualTo("Quoted description");
    }

    @Test
    void nameDefaultsToId() {
        Skill skill = parse("review.md", """
                ---
                description: reviews code
                ---
                body
                """);
        assertThat(skill.name()).isEqualTo("review");
    }

    @ParameterizedTest
    @MethodSource("invalidSkills")
    void invalidSkillIsRejected(String file, String content) {
        Result<Skill> result = parser.parse(Path.of(file), content);
        assertThat(result).isInstanceOf(Result.Err.class);
    }

    static Stream<Arguments> invalidSkills() {
        return Stream.of(
                Arguments.of("/work/flat.md", "# no frontmatter"),
                Arguments.of("/work/flat.md", "---\ndescription: x\n"),
                Arguments.of("/work/flat.md", "---\nnot a key value\n---\nbody"),
                Arguments.of("/work/skill.txt", "---\ndescription: x\n---\nbody"));
    }

    @Test
    void descriptionAtLimitIsAccepted() {
        String description = "x".repeat(SkillParser.MAX_DESCRIPTION_CHARS);
        Skill skill = parse("limit.md",
                "---\ndescription: " + description + "\n---\nbody");
        assertThat(skill.description()).hasSize(SkillParser.MAX_DESCRIPTION_CHARS);
    }

    @Test
    void descriptionAboveLimitIsRejected() {
        String description = "x".repeat(SkillParser.MAX_DESCRIPTION_CHARS + 1);
        Result<Skill> result = parser.parse(Path.of("/work/flat.md"),
                "---\ndescription: " + description + "\n---\nbody");
        assertThat(result).isInstanceOf(Result.Err.class);
    }

    @Test
    void bodyAtLimitIsAccepted() {
        String body = "x".repeat(SkillParser.MAX_BODY_CHARS);
        Skill skill = parse("limit.md",
                "---\ndescription: x\n---\n" + body);
        assertThat(skill.body()).hasSize(SkillParser.MAX_BODY_CHARS);
    }

    @Test
    void bodyAboveLimitIsRejected() {
        String body = "x".repeat(SkillParser.MAX_BODY_CHARS + 1);
        Result<Skill> result = parser.parse(Path.of("/work/flat.md"),
                "---\ndescription: x\n---\n" + body);
        assertThat(result).isInstanceOf(Result.Err.class);
    }

    @Test
    void limitsCountCodePointsNotUtf16Units() {
        String description = "\uD83D\uDE00".repeat(SkillParser.MAX_DESCRIPTION_CHARS);
        Skill skill = parse("emoji.md",
                "---\ndescription: " + description + "\n---\nbody");
        assertThat(skill.description().length()).isGreaterThan(SkillParser.MAX_DESCRIPTION_CHARS);
        assertThat(skill.description().codePointCount(0, skill.description().length()))
                .isEqualTo(SkillParser.MAX_DESCRIPTION_CHARS);
    }

    @Test
    void relativePathsAreRelativeToTheSkillDirectory() {
        Skill skill = parse("sub/commit/SKILL.md", """
                ---
                description: x
                ---
                body
                """);
        assertThat(skill.baseDirectory()).isEqualTo(Path.of("sub/commit"));
    }

    private Skill parse(String file, String content) {
        Result<Skill> result = parser.parse(Path.of(file), content);
        assertThat(result).as("parse result").isInstanceOf(Result.Ok.class);
        return result.valueOrNull();
    }
}
