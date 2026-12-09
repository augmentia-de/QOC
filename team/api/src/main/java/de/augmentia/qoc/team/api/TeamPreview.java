package de.augmentia.qoc.team.api;

import java.util.List;

/** Dry run of a {@link TeamSpec}: what would be created, plus warnings and errors. */
public record TeamPreview(
        String sha256,
        List<PlannedAgent> agents,
        List<PlannedSkill> skills,
        List<PlannedRoutine> routines,
        List<String> warnings,
        List<String> errors,
        boolean requiresApproval,
        String approvalReason
) {
    public TeamPreview {
        if (sha256 == null) sha256 = "";
        agents = agents == null ? List.of() : List.copyOf(agents);
        skills = skills == null ? List.of() : List.copyOf(skills);
        routines = routines == null ? List.of() : List.copyOf(routines);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        errors = errors == null ? List.of() : List.copyOf(errors);
        if (approvalReason == null) approvalReason = "";
    }

    public boolean ok() {
        return errors.isEmpty();
    }
}
