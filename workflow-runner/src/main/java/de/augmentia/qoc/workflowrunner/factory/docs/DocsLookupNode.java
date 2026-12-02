package de.augmentia.qoc.workflowrunner.factory.docs;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.oc.engine.core.model.TokenCount;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic docs-lookup node (P7.7).
 *
 * <p>Reads the requested version from {@code pom.xml} / {@code build.gradle} and
 * returns a structured result. No LLM is involved — the agent must cite the
 * source. A failed lookup is an explicit result ({@code LOOKUP_FAILED}), not an
 * empty string.</p>
 *
 * <p>Input (from node opts or context):</p>
 * <ul>
 *   <li>{@code project_dir} — root directory of the project</li>
 *   <li>{@code query} — documentation query</li>
 *   <li>{@code ecosystem} — {@code quarkus}, {@code langchain4j}, {@code maven}</li>
 * </ul>
 *
 * <p>Output (structured):</p>
 * <ul>
 *   <li>{@code requested_version} — version from pom.xml/build.gradle</li>
 *   <li>{@code source_version} — version of the found documentation</li>
 *   <li>{@code source_url} — URL or path of the source</li>
 *   <li>{@code fallback_used} — true if a fallback source was used</li>
 *   <li>{@code answer} — the documentation answer (or empty if not found)</li>
 *   <li>{@code status} — {@code FOUND}, {@code LOOKUP_FAILED}, or {@code ENVIRONMENT}</li>
 * </ul>
 */
public final class DocsLookupNode implements NodeHandler {

    private static final Pattern MAVEN_VERSION = Pattern.compile(
            "<version>([^<]+)</version>");
    private static final Pattern QUARKUS_VERSION = Pattern.compile(
            "quarkus[^<]*<version>([^<]+)</version>", Pattern.CASE_INSENSITIVE);
    private static final Pattern GRADLE_VERSION = Pattern.compile(
            "version\\s*=\\s*['\"]([^'\"]+)['\"]");

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();

        String projectDir = de.augmentia.qoc.workflowrunner.factory.gate.GateOptions
                .workspaceString(opts, "project_dir", "projectDir", "workspace");
        String query = GateOptionsStr(opts, "query", "q");
        String ecosystem = GateOptionsStr(opts, "ecosystem", "eco");

        if (ecosystem.isBlank()) ecosystem = "maven";

        // 1. Read requested version from pom.xml / build.gradle.
        String requestedVersion = readVersion(projectDir, ecosystem);
        structured.put("requested_version", requestedVersion);

        if (requestedVersion.isBlank()) {
            structured.put("source_version", "");
            structured.put("source_url", "");
            structured.put("fallback_used", false);
            structured.put("answer", "");
            structured.put("status", "ENVIRONMENT");
            structured.put("rationale", "No version found in pom.xml/build.gradle for ecosystem '" + ecosystem + "'");
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("ENVIRONMENT", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE,
                    null, "ENVIRONMENT");
        }

        // 2. Attempt local docs lookup (search project docs/ and qoc-config).
        String sourceVersion = "";
        String sourceUrl = "";
        String answer = "";
        boolean fallbackUsed = false;

        // Search local documentation files.
        List<Path> searchDirs = new ArrayList<>();
        if (!projectDir.isBlank()) {
            Path pd = Path.of(projectDir);
            searchDirs.add(pd.resolve("docs"));
            searchDirs.add(pd.resolve("qoc-config"));
        }

        for (Path dir : searchDirs) {
            if (!Files.isDirectory(dir)) continue;
            try (var stream = Files.walk(dir)) {
                for (Path p : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                    String name = p.getFileName().toString().toLowerCase();
                    if (!name.endsWith(".md") && !name.endsWith(".yaml") && !name.endsWith(".yml")) continue;
                    String content = Files.readString(p);
                    if (content.contains(requestedVersion) && (query.isBlank() || content.toLowerCase().contains(query.toLowerCase()))) {
                        sourceVersion = requestedVersion;
                        sourceUrl = p.toString();
                        // Extract a relevant snippet.
                        answer = extractSnippet(content, query);
                        break;
                    }
                }
            } catch (IOException ignored) {
            }
            if (!sourceUrl.isBlank()) break;
        }

        // 3. Fallback: if no exact version match, try any version.
        if (sourceUrl.isBlank()) {
            fallbackUsed = true;
            for (Path dir : searchDirs) {
                if (!Files.isDirectory(dir)) continue;
                try (var stream = Files.walk(dir)) {
                    for (Path p : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                        String name = p.getFileName().toString().toLowerCase();
                        if (!name.endsWith(".md") && !name.endsWith(".yaml") && !name.endsWith(".yml")) continue;
                        String content = Files.readString(p);
                        if (query.isBlank() || content.toLowerCase().contains(query.toLowerCase())) {
                            // Extract version from content if possible.
                            Matcher m = Pattern.compile("\\d+\\.\\d+\\.\\d+(?:\\.\\d+)?").matcher(content);
                            if (m.find()) {
                                sourceVersion = m.group();
                            }
                            sourceUrl = p.toString();
                            answer = extractSnippet(content, query);
                            break;
                        }
                    }
                } catch (IOException ignored) {
                }
                if (!sourceUrl.isBlank()) break;
            }
        }

        // 4. Determine status.
        String status;
        if (sourceUrl.isBlank()) {
            status = "LOOKUP_FAILED";
            structured.put("rationale", "No documentation found for query '" + query + "' in ecosystem '" + ecosystem + "'");
        } else if (fallbackUsed) {
            status = "FOUND";
            structured.put("rationale", "Fallback used: requested " + requestedVersion + ", found " + sourceVersion);
        } else {
            status = "FOUND";
            structured.put("rationale", "Exact version match");
        }

        structured.put("source_version", sourceVersion);
        structured.put("source_url", sourceUrl);
        structured.put("fallback_used", fallbackUsed);
        structured.put("answer", answer);
        structured.put("status", status);
        ctx.setNodeOutput(node.id(), structured);

        if ("LOOKUP_FAILED".equals(status)) {
            return new NodeResult("LOOKUP_FAILED", structured, null,
                    NodeResult.Status.FAILED, null, null,
                    TokenCount.zero(),
                    de.augmentia.qoc.workflowrunner.model.GlobalStatus.NON_RETRYABLE_FAILURE,
                    null, "LOOKUP_FAILED");
        }
        return new NodeResult(status, structured);
    }

    private static String readVersion(String projectDir, String ecosystem) {
        if (projectDir == null || projectDir.isBlank()) return "";
        Path base = Path.of(projectDir);
        // Try pom.xml first.
        Path pom = base.resolve("pom.xml");
        if (Files.isRegularFile(pom)) {
            try {
                String content = Files.readString(pom);
                // Look for quarkus version property or dependency version.
                if ("quarkus".equalsIgnoreCase(ecosystem)) {
                    Matcher m = Pattern.compile("quarkus[^<]*<version>([^<]+)</version>", Pattern.CASE_INSENSITIVE).matcher(content);
                    if (m.find()) return m.group(1).trim();
                    // Try property.
                    m = Pattern.compile("<quarkus\\.platform\\.version>([^<]+)</quarkus\\.platform\\.version>").matcher(content);
                    if (m.find()) return m.group(1).trim();
                    m = Pattern.compile("<quarkus\\.version>([^<]+)</quarkus\\.version>").matcher(content);
                    if (m.find()) return m.group(1).trim();
                }
                if ("langchain4j".equalsIgnoreCase(ecosystem)) {
                    Matcher m = Pattern.compile("langchain4j[^<]*<version>([^<]+)</version>", Pattern.CASE_INSENSITIVE).matcher(content);
                    if (m.find()) return m.group(1).trim();
                }
                // Fallback: project version.
                Matcher m = Pattern.compile("<version>([^<]+)</version>").matcher(content);
                if (m.find()) return m.group(1).trim();
            } catch (IOException ignored) {
            }
        }
        // Try build.gradle.
        Path gradle = base.resolve("build.gradle");
        if (Files.isRegularFile(gradle)) {
            try {
                String content = Files.readString(gradle);
                Matcher m = GRADLE_VERSION.matcher(content);
                if (m.find()) return m.group(1).trim();
            } catch (IOException ignored) {
            }
        }
        return "";
    }

    private static String extractSnippet(String content, String query) {
        if (query == null || query.isBlank()) {
            return content.length() > 500 ? content.substring(0, 500) : content;
        }
        int idx = content.toLowerCase().indexOf(query.toLowerCase());
        if (idx < 0) return "";
        int start = Math.max(0, idx - 100);
        int end = Math.min(content.length(), idx + query.length() + 200);
        return content.substring(start, end).trim();
    }

    // Helper to avoid name collision with GateOptions (not imported).
    private static String GateOptionsStr(Map<String, Object> opts, String... keys) {
        for (String k : keys) {
            Object v = opts.get(k);
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v).trim();
        }
        return "";
    }
}
