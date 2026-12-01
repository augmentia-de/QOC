package de.augmentia.qoc.workflowrunner.skill;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class SkillLinterTest {

    private static final Path SKILLS_ROOT = Path.of("../qoc-config", "skills");

    @Test
    void allSkillsHaveFrontmatter() throws IOException {
        List<Path> skillFiles = findSkillFiles();
        List<String> violations = new ArrayList<>();
        for (Path skill : skillFiles) {
            String content = Files.readString(skill);
            if (!content.startsWith("---")) {
                violations.add(skill + ": missing frontmatter");
                continue;
            }
            int end = content.indexOf("---", 3);
            if (end < 0) {
                violations.add(skill + ": unterminated frontmatter");
                continue;
            }
            String frontmatter = content.substring(3, end);
            if (!frontmatter.contains("name:")) violations.add(skill + ": missing 'name' in frontmatter");
            if (!frontmatter.contains("description:")) violations.add(skill + ": missing 'description' in frontmatter");
            if (!frontmatter.contains("when-to-use:")) violations.add(skill + ": missing 'when-to-use' in frontmatter");
        }
        assertTrue(violations.isEmpty(), "Skill frontmatter violations:\n" + String.join("\n", violations));
    }

    @Test
    void allSkillsHaveCheckSection() throws IOException {
        List<Path> skillFiles = findSkillFiles();
        List<String> violations = new ArrayList<>();
        for (Path skill : skillFiles) {
            String content = Files.readString(skill);
            if (!content.contains("## Check")) {
                violations.add(skill + ": missing '## Check' section");
            }
        }
        assertTrue(violations.isEmpty(), "Skill check-section violations:\n" + String.join("\n", violations));
    }

    @Test
    void skillBundlesHaveAtMostThreeModules() throws IOException {
        List<Path> skillFiles = findSkillFiles();
        List<String> violations = new ArrayList<>();
        for (Path skill : skillFiles) {
            String content = Files.readString(skill);
            long moduleCount = content.lines()
                    .filter(l -> l.trim().startsWith("- ") && (l.contains("module") || l.contains("Module")))
                    .count();
            if (moduleCount > 3) {
                violations.add(skill + ": " + moduleCount + " modules (max 3)");
            }
        }
        assertTrue(violations.isEmpty(), "Skill module-count violations:\n" + String.join("\n", violations));
    }

    private List<Path> findSkillFiles() throws IOException {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(SKILLS_ROOT)) return result;
        try (Stream<Path> walk = Files.walk(SKILLS_ROOT)) {
            walk.filter(p -> p.getFileName().toString().equals("SKILL.md"))
                    .forEach(result::add);
        }
        return result;
    }
}
