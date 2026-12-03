package de.augmentia.qoc.workflowrunner.factory.intake;

import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.oc.engine.core.model.TokenCount;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Deterministic LST/dependency smoke analyzer.
 *
 * <p>The full OpenRewrite-based LST is not part of the core runtime. This node
 * implements the phase-1 contract from the factory plan: it scans Java sources,
 * records package/import relationships in a partial dependency graph and
 * reports circular project dependencies. It is deliberately source-based and
 * dependency-free so it also works in the native-core profile.</p>
 */
public final class LstAndDependencyAnalyzerNode implements NodeHandler {

    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern IMPORT = Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?([\\w.]+(?:\\.\\*)?)\\s*;");
    private static final Pattern TYPE = Pattern.compile(
            "(?m)^\\s*(?:(?:public|protected|private|abstract|final|static|sealed|non-sealed|strictfp)\\s+)*"
                    + "(?:class|interface|enum|record)\\s+(\\w+)");

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Path workspace = NodeDispatchHelper.workspace(opts);
            Path sourceRoot = workspace.resolve("src/main/java");
            if (!Files.isDirectory(sourceRoot)) sourceRoot = workspace;
            if (!Files.isDirectory(sourceRoot)) {
                throw new IOException("source root is not a directory: " + sourceRoot);
            }

            List<SourceFile> sources = readSources(sourceRoot);
            Map<String, SourceFile> byFqn = new LinkedHashMap<>();
            for (SourceFile source : sources) byFqn.put(source.fqn(), source);

            Map<String, List<String>> adjacency = new LinkedHashMap<>();
            List<Map<String, Object>> graphNodes = new ArrayList<>();
            List<Map<String, Object>> graphEdges = new ArrayList<>();
            Set<String> edgeKeys = new HashSet<>();

            for (SourceFile source : sources) {
                graphNodes.add(Map.of(
                        "id", source.fqn(),
                        "path", source.relativePath(),
                        "package", source.packageName()));
                List<String> targets = new ArrayList<>();
                for (String imported : source.imports()) {
                    for (String target : resolveImports(imported, byFqn)) {
                        if (target.equals(source.fqn())) continue;
                        adjacency.computeIfAbsent(source.fqn(), k -> new ArrayList<>()).add(target);
                        targets.add(target);
                        String key = source.fqn() + "->" + target;
                        if (edgeKeys.add(key)) {
                            graphEdges.add(Map.of(
                                    "source", source.fqn(),
                                    "target", target,
                                    "kind", "import"));
                        }
                    }
                }
                adjacency.computeIfAbsent(source.fqn(), k -> new ArrayList<>()).addAll(targets);
            }

            List<String> cycles = findCycles(adjacency);
            structured.put("status", "ANALYZED");
            structured.put("outcome", "ANALYZED");
            structured.put("lst_artifact_ref", sourceRoot.toAbsolutePath().normalize().toString());
            structured.put("partial_dependency_graph", Map.of(
                    "nodes", graphNodes,
                    "edges", graphEdges));
            structured.put("reuse_candidates", List.of());
            structured.put("circular_dependencies", cycles);
            structured.put("target_modules", NodeDispatchHelper.strList(
                    NodeDispatchHelper.optAny(opts, "target_modules", "targetModules")));
            structured.put("rationale", "Analyzed " + sources.size()
                    + " Java sources, " + graphEdges.size() + " project imports, "
                    + cycles.size() + " circular dependencies.");

            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("ANALYZED", structured, null, NodeResult.Status.COMPLETED,
                    null, null, TokenCount.zero(), GlobalStatus.SUCCESS, null, "");
        } catch (Exception e) {
            structured.put("status", "BUILD_ENV_BROKEN");
            structured.put("outcome", "BUILD_ENV_BROKEN");
            structured.put("rationale", e.getMessage());
            structured.put("partial_dependency_graph", Map.of("nodes", List.of(), "edges", List.of()));
            structured.put("reuse_candidates", List.of());
            structured.put("circular_dependencies", List.of());
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("BUILD_ENV_BROKEN", structured, null, NodeResult.Status.FAILED,
                    null, null, TokenCount.zero(), GlobalStatus.RETRYABLE_FAILURE,
                    null, "BUILD_ENV_BROKEN");
        }
    }

    private static List<SourceFile> readSources(Path root) throws IOException {
        List<SourceFile> sources = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path path : files
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .filter(p -> !containsSegment(root.relativize(p), "target"))
                    .filter(p -> !containsSegment(root.relativize(p), ".git"))
                    .filter(p -> !containsSegment(root.relativize(p), "build"))
                    .sorted()
                    .toList()) {
                String text = Files.readString(path);
                String packageName = match(PACKAGE, text, "");
                String typeName = match(TYPE, text, stripExtension(path.getFileName().toString()));
                String fqn = packageName.isBlank() ? typeName : packageName + "." + typeName;
                sources.add(new SourceFile(
                        fqn, packageName, root.relativize(path).toString().replace('\\', '/'),
                        readImports(text)));
            }
        }
        return sources;
    }

    private static List<String> readImports(String text) {
        List<String> imports = new ArrayList<>();
        Matcher matcher = IMPORT.matcher(text);
        while (matcher.find()) imports.add(matcher.group(1));
        return imports;
    }

    private static List<String> resolveImports(String imported, Map<String, SourceFile> byFqn) {
        if (!imported.endsWith(".*")) {
            return byFqn.containsKey(imported) ? List.of(imported) : List.of();
        }
        String packagePrefix = imported.substring(0, imported.length() - 2) + ".";
        List<String> matches = new ArrayList<>();
        for (String fqn : byFqn.keySet()) {
            if (fqn.startsWith(packagePrefix)) matches.add(fqn);
        }
        return matches;
    }

    private static List<String> findCycles(Map<String, List<String>> adjacency) {
        Set<String> visited = new HashSet<>();
        Set<String> onStack = new HashSet<>();
        Deque<String> stack = new ArrayDeque<>();
        Set<String> cycles = new TreeSet<>();
        for (String node : new TreeSet<>(adjacency.keySet())) {
            dfs(node, adjacency, visited, onStack, stack, cycles);
        }
        return new ArrayList<>(cycles);
    }

    private static void dfs(String node, Map<String, List<String>> adjacency,
                            Set<String> visited, Set<String> onStack,
                            Deque<String> stack, Set<String> cycles) {
        if (visited.contains(node)) return;
        visited.add(node);
        onStack.add(node);
        stack.push(node);
        for (String next : adjacency.getOrDefault(node, List.of())) {
            if (!visited.contains(next)) {
                dfs(next, adjacency, visited, onStack, stack, cycles);
            } else if (onStack.contains(next)) {
                List<String> cycle = new ArrayList<>();
                for (String current : stack) {
                    cycle.add(current);
                    if (current.equals(next)) break;
                }
                java.util.Collections.reverse(cycle);
                cycle.add(next);
                cycles.add(String.join(" -> ", cycle));
            }
        }
        stack.pop();
        onStack.remove(node);
    }

    private static boolean containsSegment(Path path, String segment) {
        for (Path part : path) {
            if (segment.equals(part.toString())) return true;
        }
        return false;
    }

    private static String match(Pattern pattern, String text, String fallback) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : fallback;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    private record SourceFile(String fqn, String packageName, String relativePath, List<String> imports) {}
}
