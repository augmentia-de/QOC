package de.augmentia.qoc.workflowrunner.factory.gate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Token-based clone detector: sliding window of N normalised lines, hashed.
 * A window hash that appears in more than one location (different file or
 * non-overlapping position) counts as a clone. The result is the number of
 * distinct clone windows.
 */
public final class CloneDetector {

    private CloneDetector() {}

    public record CloneReport(int cloneWindows, int filesScanned, List<String> cloneLocations) {}

    public static CloneReport detect(Path workspace, List<String> relativeRoots, int minLines) {
        if (minLines < 2) minLines = 5;
        List<Path> files = javaFiles(workspace, relativeRoots);
        // window hash -> list of locations
        Map<String, List<String>> windows = new LinkedHashMap<>();
        for (Path file : files) {
            String relative = workspace.relativize(file).toString().replace('\\', '/');
            List<String> lines = normalisedLines(file);
            if (lines.size() < minLines) continue;
            for (int i = 0; i + minLines <= lines.size(); i++) {
                StringBuilder window = new StringBuilder();
                for (int j = 0; j < minLines; j++) {
                    window.append(lines.get(i + j)).append('\n');
                }
                String hash = sha256(window.toString());
                windows.computeIfAbsent(hash, k -> new ArrayList<>()).add(relative + ":" + (i + 1));
            }
        }
        int cloneWindows = 0;
        List<String> cloneLocations = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : windows.entrySet()) {
            // distinct locations (different files or non-overlapping positions)
            Set<String> distinctFiles = new java.util.HashSet<>();
            for (String loc : e.getValue()) {
                distinctFiles.add(loc.substring(0, loc.lastIndexOf(':')));
            }
            if (e.getValue().size() > 1 && distinctFiles.size() >= 1) {
                // clone if same window appears in at least two distinct locations
                // (same file non-overlapping counts as a clone)
                if (e.getValue().size() >= 2) {
                    cloneWindows++;
                    cloneLocations.add(e.getValue().get(0) + " <-> " + e.getValue().get(1));
                }
            }
        }
        return new CloneReport(cloneWindows, files.size(), cloneLocations);
    }

    private static List<Path> javaFiles(Path workspace, List<String> roots) {
        List<Path> out = new ArrayList<>();
        List<String> effectiveRoots = (roots == null || roots.isEmpty()) ? List.of("src") : roots;
        for (String root : effectiveRoots) {
            Path start = (root == null || root.isBlank()) ? workspace : workspace.resolve(root).normalize();
            if (!start.startsWith(workspace)) start = workspace;
            if (Files.isRegularFile(start)) {
                if (start.toString().endsWith(".java")) out.add(start);
                continue;
            }
            if (!Files.isDirectory(start)) continue;
            try (var stream = Files.walk(start)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".java"))
                        .forEach(out::add);
            } catch (Exception e) {
                // skip
            }
        }
        return out;
    }

    private static List<String> normalisedLines(Path file) {
        List<String> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                if (t.startsWith("//")) continue;
                // strip trailing // comments
                int idx = t.indexOf("//");
                if (idx >= 0) t = t.substring(0, idx).trim();
                if (t.isEmpty()) continue;
                out.add(t);
            }
        } catch (Exception e) {
            // skip
        }
        return out;
    }

    private static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}