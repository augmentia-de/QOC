package de.augmentia.qoc.workflowrunner.factory.buildtool;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Erkennt das Build-Tool eines Workspaces aus den vorhandenen Build-Dateien.
 *
 * <p>Die Erkennung ist absichtlich dateibasiert und kennt keine
 * Tool-spezifischen Kommandos — die kommen aus dem Technologie-Profil.</p>
 */
public final class BuildToolDetector {

    /** Erkanntes Build-Tool. */
    public enum Kind { MAVEN, GRADLE, UNKNOWN }

    /**
     * @param kind      erkanntes Tool
     * @param buildFile Pfad relativ zum Workspace, oder {@code ""}
     * @param wrapper   {@code true} wenn ein Wrapper vorhanden ist
     */
    public record Result(Kind kind, String buildFile, boolean wrapper) {}

    private static final List<String> MAVEN_FILES = List.of("pom.xml");
    private static final List<String> GRADLE_FILES =
            List.of("build.gradle.kts", "build.gradle");

    private BuildToolDetector() {}

    /**
     * Erkennt das Build-Tool. Bei mehreren Treffern gewinnt Maven (Vorrang,
     * weil ein Hybrid-Projekt mit {@code pom.xml} historisch Maven ist).
     */
    public static Result detect(Path workspace) {
        if (workspace == null) return new Result(Kind.UNKNOWN, "", false);
        Path root = workspace.toAbsolutePath().normalize();
        for (String name : MAVEN_FILES) {
            if (Files.isRegularFile(root.resolve(name))) {
                return new Result(Kind.MAVEN, name,
                        Files.isRegularFile(root.resolve("mvnw")));
            }
        }
        for (String name : GRADLE_FILES) {
            if (Files.isRegularFile(root.resolve(name))) {
                return new Result(Kind.GRADLE, name,
                        Files.isRegularFile(root.resolve("gradlew")));
            }
        }
        return new Result(Kind.UNKNOWN, "", false);
    }
}