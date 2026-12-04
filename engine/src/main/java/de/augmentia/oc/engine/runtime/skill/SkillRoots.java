package de.augmentia.oc.engine.runtime.skill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Resolves the roots scanned for skills.
 *
 * <p>{@code workspaceOnly} is a safety switch: when enabled, only
 * {@code <workspace>/skills} is read. Global directories, qoc-config,
 * configured paths and extra roots are ignored. This prevents a workflow run
 * from picking up skills outside the project workspace.</p>
 */
public final class SkillRoots {

    private SkillRoots() {}

    public static List<Path> resolve(Path workspace,
                                     boolean workspaceOnly,
                                     boolean loadWorkspace,
                                     boolean loadGlobal,
                                     boolean loadQocConfig,
                                     String qocConfigDir,
                                     List<String> configuredPaths,
                                     String extraRoots) {
        Path ws = workspace == null ? Path.of(".") : workspace.toAbsolutePath().normalize();
        LinkedHashSet<Path> roots = new LinkedHashSet<>();
        if (workspaceOnly) {
            roots.add(ws.resolve("skills").normalize());
            return List.copyOf(roots);
        }

        if (loadWorkspace) {
            roots.add(ws.resolve("skill").normalize());
            roots.add(ws.resolve("skills").normalize());
            roots.add(ws.resolve(".opencode").resolve("skills").normalize());
        }
        if (loadGlobal) {
            roots.add(Path.of(System.getProperty("user.home", "."),
                    ".config", "opencode", "skills").toAbsolutePath().normalize());
        }
        if (loadQocConfig) {
            String qocDir = qocConfigDir == null ? "" : qocConfigDir.trim();
            if (qocDir.isBlank()) {
                Path candidate = ws.resolveSibling("qoc-config");
                if (Files.isDirectory(candidate)) qocDir = candidate.toString();
            }
            if (!qocDir.isBlank()) {
                Path root = Path.of(qocDir).toAbsolutePath().normalize();
                roots.add(root.resolve("skills"));
                roots.add(root.resolve(".opencode").resolve("skills"));
            }
        }
        if (configuredPaths != null) {
            for (String configured : configuredPaths) {
                add(roots, ws, configured);
            }
        }
        if (extraRoots != null && !extraRoots.isBlank()) {
            for (String extra : extraRoots.split(",")) {
                add(roots, ws, extra);
            }
        }
        return List.copyOf(roots);
    }

    private static void add(LinkedHashSet<Path> roots, Path workspace, String configured) {
        if (configured == null || configured.isBlank()) return;
        Path path = Path.of(configured.trim());
        roots.add((path.isAbsolute() ? path : workspace.resolve(path)).normalize());
    }
}
