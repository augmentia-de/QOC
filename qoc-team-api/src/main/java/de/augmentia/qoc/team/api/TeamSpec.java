package de.augmentia.qoc.team.api;

import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProjectId;

import java.util.List;
import java.util.Map;

/**
 * What a person wants to create. The server may add or reject fields; it
 * never executes a plan that was sent along.
 */
public record TeamSpec(
        ProjectId projectId,
        String name,
        String description,
        Option<String> packId,
        List<TeamMember> members,
        Map<String, String> names,     // pack slots -> chosen names
        Map<String, String> answers,   // answers to the pack asks
        TeamPolicy policy,
        String workspaceHint,
        boolean persistAgents          // true = persist agents globally; needs approval
) {
    public TeamSpec {
        if (projectId == null) throw new IllegalArgumentException("projectId must not be null");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("team name must not be blank");
        if (packId == null) packId = Option.none();
        members = members == null ? List.of() : List.copyOf(members);
        names = names == null ? Map.of() : Map.copyOf(names);
        answers = answers == null ? Map.of() : Map.copyOf(answers);
        policy = policy == null ? TeamPolicy.defaults() : policy;
        if (description == null) description = "";
        if (workspaceHint == null) workspaceHint = "";
    }
}
