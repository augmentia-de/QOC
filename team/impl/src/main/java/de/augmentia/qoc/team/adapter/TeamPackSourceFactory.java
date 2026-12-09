package de.augmentia.qoc.team.adapter;

import de.augmentia.qoc.team.store.TeamPackSource;

import java.nio.file.Path;
import java.util.List;

/** Public factory for {@link TeamPackSource} implementations. */
public final class TeamPackSourceFactory {

    private TeamPackSourceFactory() {
    }

    public static TeamPackSource classpath() {
        return new ClasspathTeamPackSource(TeamPackSourceFactory.class.getClassLoader());
    }

    public static TeamPackSource classpath(ClassLoader loader) {
        return new ClasspathTeamPackSource(loader);
    }

    public static TeamPackSource directory(Path root) {
        return new FileTeamPackSource(root);
    }

    /**
     * {@code file:} paths become a directory source, everything else stays on
     * the classpath. Returns a source that never fails on a missing root.
     */
    public static TeamPackSource create(String location) {
        if (location == null || location.isBlank()) return classpath();
        String trimmed = location.trim();
        if (trimmed.startsWith("file:")) {
            return directory(Path.of(trimmed.substring("file:".length())));
        }
        return classpath();
    }

    /** Ids a source can list; classpath sources list nothing but accept lookups. */
    public static List<String> ids(TeamPackSource source) {
        return source == null ? List.of() : source.ids();
    }
}
