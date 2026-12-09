package de.augmentia.qoc.team.app;

import de.augmentia.qoc.team.domain.TeamPack;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TeamPackValidatorTest {

    private final TeamPackValidator validator = new TeamPackValidator(java.util.Set.of("auto", "gpt-5"));

    private static Map<String, Object> agent(String slot, boolean lead, String name) {
        Map<String, Object> agent = new LinkedHashMap<>();
        agent.put("slot", slot);
        agent.put("lead", lead);
        agent.put("name", name);
        agent.put("role", "Role");
        agent.put("persona", "Persona");
        agent.put("soul", "Soul");
        agent.put("model", "auto");
        return agent;
    }

    private static Map<String, Object> manifest() {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema_version", 1);
        manifest.put("id", "coding-team");
        manifest.put("agents", List.of(agent("lead", true, "TechLead"), agent("dev", false, "Dev")));
        manifest.put("skills", List.of(Map.of("owner", "lead", "name", "check", "body", "body")));
        manifest.put("routines", List.of(Map.of("owner", "lead", "name", "daily", "cron", "0 9 * * *")));
        manifest.put("asks", List.of(Map.of("id", "repo", "label", "Which repo?")));
        return manifest;
    }

    private TeamPack pack(Map<String, Object> raw) {
        return de.augmentia.qoc.team.adapter.PackJsonAccess.parse(raw);
    }

    @Test
    void validPackPasses() {
        assertThat(validator.validate(pack(manifest())).ok()).isTrue();
    }

    @Test
    void forbiddenAuthorityKeysAreRejected() {
        for (String key : List.of("permissions", "tools", "mcpServers", "provider", "policy", "hiring")) {
            Map<String, Object> raw = manifest();
            raw.put(key, "anything");
            TeamPackValidator.ValidationResult result = validator.validate(pack(raw));
            assertThat(result.ok()).as(key).isFalse();
            assertThat(result.errors()).anyMatch(e -> e.contains("forbidden"));
        }
    }

    @Test
    void secretsAreRejected() {
        Map<String, Object> raw = manifest();
        raw.put("instructions", "api_key = sk-abcdefghijklmnopqrstuvwxyz");
        assertThat(validator.validate(pack(raw)).errors())
                .anyMatch(e -> e.contains("key, token or password"));
    }

    @Test
    void exactlyOneLeadAndOneToSixAgents() {
        Map<String, Object> noLead = manifest();
        noLead.put("agents", List.of(agent("lead", false, "A")));
        assertThat(validator.validate(pack(noLead)).errors())
                .anyMatch(e -> e.contains("exactly one"));

        Map<String, Object> twoLeads = manifest();
        twoLeads.put("agents", List.of(agent("a", true, "A"), agent("b", true, "B")));
        assertThat(validator.validate(pack(twoLeads)).errors())
                .anyMatch(e -> e.contains("exactly one"));

        Map<String, Object> empty = manifest();
        empty.put("agents", List.of());
        assertThat(validator.validate(pack(empty)).errors())
                .anyMatch(e -> e.contains("1 to 6"));
    }

    @Test
    void unknownFieldsAndDuplicateSlotsAreRejected() {
        Map<String, Object> unknown = manifest();
        unknown.put("approvalMode", "auto");
        assertThat(validator.validate(pack(unknown)).errors())
                .anyMatch(e -> e.contains("unknown pack field"));

        Map<String, Object> duplicate = manifest();
        duplicate.put("agents", List.of(agent("same", true, "A"), agent("same", false, "B")));
        assertThat(validator.validate(pack(duplicate)).errors())
                .anyMatch(e -> e.contains("duplicate agent slot"));
    }

    @Test
    void modelMustBeAllowedByHost() {
        Map<String, Object> raw = manifest();
        Map<String, Object> first = new LinkedHashMap<>(agent("lead", true, "Lead"));
        first.put("model", "untrusted-model");
        raw.put("agents", List.of(first));
        assertThat(validator.validate(pack(raw)).errors())
                .anyMatch(e -> e.contains("model not allowed"));
    }

    @Test
    void routineLimitIsEnforced() {
        Map<String, Object> raw = manifest();
        List<Map<String, Object>> routines = new java.util.ArrayList<>();
        for (int i = 0; i < 11; i++) {
            routines.add(Map.of("owner", "lead", "name", "r" + i, "cron", "0 9 * * *"));
        }
        raw.put("routines", routines);
        assertThat(validator.validate(pack(raw)).errors())
                .anyMatch(e -> e.contains("more than 10 routines"));
    }
}
