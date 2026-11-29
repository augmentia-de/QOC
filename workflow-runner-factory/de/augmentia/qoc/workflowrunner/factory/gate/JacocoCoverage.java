package de.augmentia.qoc.workflowrunner.factory.gate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads instruction coverage from a JaCoCo CSV report.
 */
public final class JacocoCoverage {

    private JacocoCoverage() {}

    public static Double read(Path workspace, String reportPath) {
        if (workspace == null) return null;
        String path = (reportPath == null || reportPath.isBlank())
                ? "target/site/jacoco/jacoco.csv" : reportPath;
        Path report = path.startsWith("/") ? Path.of(path) : workspace.resolve(path);
        report = report.normalize();
        if (!Files.isRegularFile(report)) return null;
        try {
            long missed = 0, covered = 0;
            for (String line : Files.readAllLines(report, StandardCharsets.UTF_8)) {
                String[] cols = line.split(",");
                if (cols.length < 5 || "INSTRUCTION_MISSED".equals(cols[3])) continue;
                try {
                    missed += Long.parseLong(cols[3].trim());
                    covered += Long.parseLong(cols[4].trim());
                } catch (NumberFormatException ignored) {
                }
            }
            if (missed + covered > 0) {
                return Math.round(100.0 * covered / (missed + covered) * 10.0) / 10.0;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }
}