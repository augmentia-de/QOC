package de.augmentia.qoc.workflowrunner.factory.scaffold;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Lightweight, deterministic project scaffolder.
 *
 * <p>Templates are either loaded from {@code templates/<template_id>} on the
 * classpath or from an external template directory. Every file is rendered
 * with simple Mustache-style {@code {{placeholder}}} substitution. Rendering
 * is checked for path traversal and conflicts before a single file is written;
 * an existing target makes the whole operation fail with
 * {@code TEMPLATE_CONFLICT}.</p>
 */
public final class Scaffolder {

    public enum Outcome {
        SCAFFOLDED,
        TEMPLATE_CONFLICT
    }

    public record Result(
            Outcome outcome,
            String templateId,
            List<String> scaffoldedFiles,
            List<String> initialArchunitRules,
            String conflictDetails
    ) {
        public Result {
            templateId = templateId == null ? "" : templateId;
            scaffoldedFiles = scaffoldedFiles == null ? List.of() : List.copyOf(scaffoldedFiles);
            initialArchunitRules = initialArchunitRules == null ? List.of() : List.copyOf(initialArchunitRules);
        }

        public boolean scaffolded() {
            return outcome == Outcome.SCAFFOLDED;
        }
    }

    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{\\{?\\s*([A-Za-z0-9_.-]+)\\s*\\}?\\}\\}");
    private static final Pattern JAVA_PACKAGE =
            Pattern.compile("^[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)*$");
    private static final Pattern TEMPLATE_ID = Pattern.compile("^[A-Za-z0-9._-]+$");

    private static final String CLASS_PATH_ROOT = "templates/";

    public Result scaffold(Path workspace, String templateId, String serviceName,
                           String basePackage) {
        return scaffold(workspace, templateId, serviceName, basePackage, Map.of(), null);
    }

    public Result scaffold(Path workspace, String templateId, String serviceName,
                           String basePackage, Map<String, ?> bomVersions) {
        return scaffold(workspace, templateId, serviceName, basePackage, bomVersions, null);
    }

    public Result scaffold(Path workspace, String templateId, String serviceName,
                           String basePackage, Map<String, ?> bomVersions, Path templateRoot) {
        if (workspace == null) return conflict(templateId, "workspace_path is required");
        Path root = workspace.toAbsolutePath().normalize();
        if (Files.exists(root) && !Files.isDirectory(root)) {
            return conflict(templateId, "workspace_path is not a directory: " + root);
        }
        if (!Files.isDirectory(root)) {
            try {
                Files.createDirectories(root);
            } catch (IOException e) {
                return conflict(templateId, "cannot create workspace directory: " + root + ": " + e.getMessage());
            }
        }
        if (templateId == null || templateId.isBlank()) {
            return conflict(templateId, "template_id is required");
        }
        String id = templateId.trim();
        if (!TEMPLATE_ID.matcher(id).matches() || ".".equals(id) || id.contains("..")) {
            return conflict(id, "template_id contains unsupported characters: " + id);
        }
        if (serviceName == null || serviceName.isBlank()) {
            return conflict(id, "service_name is required");
        }
        if (basePackage == null || basePackage.isBlank()) {
            return conflict(id, "base_package is required");
        }
        String packageName = basePackage.trim();
        if (!JAVA_PACKAGE.matcher(packageName).matches()) {
            return conflict(id, "base_package is not a valid Java package: " + packageName);
        }

        List<TemplateFile> templates = loadTemplates(id, templateRoot);
        if (templates.isEmpty()) {
            return conflict(id, "template not found: " + id);
        }

        Map<String, String> variables = variables(id, serviceName.trim(), packageName, bomVersions);
        List<RenderedFile> rendered = new ArrayList<>();
        Set<Path> targets = new LinkedHashSet<>();
        List<String> conflicts = new ArrayList<>();
        for (TemplateFile template : templates) {
            String relative = render(template.path(), variables).replace('\\', '/');
            while (relative.startsWith("./")) relative = relative.substring(2);
            for (String suffix : List.of(".tmpl", ".mustache", ".template")) {
                if (relative.endsWith(suffix)) {
                    relative = relative.substring(0, relative.length() - suffix.length());
                    break;
                }
            }
            if (relative.isBlank() || relative.startsWith("/") || hasParentSegment(relative)) {
                conflicts.add("unsafe template path: " + template.path());
                continue;
            }
            Path target = root.resolve(relative).normalize();
            if (!target.startsWith(root) || target.equals(root)) {
                conflicts.add("template path escapes workspace: " + relative);
                continue;
            }
            if (!targets.add(target)) {
                conflicts.add("duplicate scaffold target: " + relative);
                continue;
            }
            String renderedContent = render(template.content(), variables);
            if (Files.exists(target)) {
                // Idempotent: an identical existing file is treated as already
                // scaffolded (no conflict, no overwrite). A differing file is a
                // genuine template conflict.
                try {
                    String existing = Files.readString(target, StandardCharsets.UTF_8);
                    if (!existing.equals(renderedContent)) {
                        conflicts.add("target already exists with different content: " + relative);
                        continue;
                    }
                } catch (IOException e) {
                    conflicts.add("cannot read existing target: " + relative);
                    continue;
                }
            }
            rendered.add(new RenderedFile(relative, target, renderedContent));
        }
        if (!conflicts.isEmpty()) {
            return new Result(Outcome.TEMPLATE_CONFLICT, id, List.of(), List.of(),
                    String.join("; ", conflicts));
        }

        rendered.sort(Comparator.comparing(RenderedFile::relativePath));
        List<String> written = new ArrayList<>();
        try {
            for (RenderedFile file : rendered) {
                if (file.target().getParent() != null) Files.createDirectories(file.target().getParent());
                if (!Files.exists(file.target())) {
                    Files.writeString(file.target(), file.content(), StandardCharsets.UTF_8);
                }
                written.add(file.relativePath());
            }
        } catch (IOException e) {
            return new Result(Outcome.TEMPLATE_CONFLICT, id, written, List.of(),
                    "cannot write scaffold: " + e.getMessage());
        }
        return new Result(Outcome.SCAFFOLDED, id, written,
                archUnitRules(packageName), null);
    }

    /** Public for focused tests; returns the deterministic variable map. */
    public static Map<String, String> variables(String templateId, String serviceName,
                                                String basePackage, Map<String, ?> bomVersions) {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("template_id", templateId);
        vars.put("templateId", templateId);
        vars.put("service_name", serviceName);
        vars.put("serviceName", serviceName);
        vars.put("base_package", basePackage);
        vars.put("basePackage", basePackage);
        vars.put("basePackagePath", basePackage.replace('.', '/'));
        vars.put("package_name", basePackage);
        vars.put("packageName", basePackage);
        vars.put("java_version", "21");
        vars.put("javaVersion", "21");
        vars.put("quarkus_platform_version", "3.40.1.1");
        vars.put("quarkusPlatformVersion", "3.40.1.1");
        vars.put("quarkus_version", "3.40.1");
        vars.put("quarkusVersion", "3.40.1");
        vars.put("archunit_version", "1.3.0");
        vars.put("archunitVersion", "1.3.0");
        vars.put("spring_boot_version", "3.3.5");
        vars.put("springBootVersion", "3.3.5");
        if (bomVersions != null) {
            for (Map.Entry<String, ?> entry : bomVersions.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String key = entry.getKey().trim();
                String value = String.valueOf(entry.getValue());
                if (key.isEmpty()) continue;
                vars.put(key, value);
                vars.put("bom." + key, value);
                vars.put("bom_versions." + key, value);
                String snake = toSnakeCase(key);
                String camel = toCamelCase(snake);
                vars.put(snake, value);
                vars.put(camel, value);
                // Template authors use the `_version` suffix (spring_boot_version),
                // while the BOM key is the bare artifact family (spring-boot).
                vars.put(snake + "_version", value);
            }
        }
        return vars;
    }

    private static String toSnakeCase(String value) {
        String text = value.replace('-', '_').replace('.', '_');
        StringBuilder out = new StringBuilder(text.length() + 4);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0 && out.charAt(out.length() - 1) != '_') out.append('_');
                out.append(Character.toLowerCase(c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String toCamelCase(String snake) {
        StringBuilder out = new StringBuilder(snake.length());
        boolean upper = false;
        for (int i = 0; i < snake.length(); i++) {
            char c = snake.charAt(i);
            if (c == '_') {
                upper = true;
            } else if (upper) {
                out.append(Character.toUpperCase(c));
                upper = false;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Public for focused tests: simple, deterministic placeholder rendering. */
    public static String render(String template, Map<String, String> variables) {
        if (template == null || template.isEmpty() || variables == null || variables.isEmpty()) {
            return template == null ? "" : template;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = variables.get(key);
            if (value == null) {
                matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group()));
            } else {
                matcher.appendReplacement(out, Matcher.quoteReplacement(value));
            }
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static List<String> archUnitRules(String basePackage) {
        return List.of(
                "classes().that().resideInAPackage(\"" + basePackage
                        + ".controller..\").should().onlyBeAccessed().byAnyPackage(\""
                        + basePackage + ".controller..\", \"" + basePackage + ".config..\")",
                "classes().that().resideInAPackage(\"" + basePackage
                        + ".service..\").should().notDependOnClassesThat().resideInAPackage(\""
                        + basePackage + ".controller..\")",
                "classes().that().resideInAPackage(\"" + basePackage
                        + ".repository..\").should().onlyBeAccessed().byAnyPackage(\""
                        + basePackage + ".service..\")"
        );
    }

    private static boolean hasParentSegment(String path) {
        for (String segment : path.split("/")) {
            if ("..".equals(segment)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Template loading
    // ------------------------------------------------------------------

    private record TemplateFile(String path, String content) {}

    private record RenderedFile(String relativePath, Path target, String content) {}

    private static List<TemplateFile> loadTemplates(String templateId, Path templateRoot) {
        List<TemplateFile> files = templateRoot != null
                ? loadExternalTemplates(templateId, templateRoot)
                : List.of();
        if (files.isEmpty()) files = loadClasspathTemplates(templateId);
        files.sort(Comparator.comparing(TemplateFile::path));
        return files;
    }

    private static List<TemplateFile> loadExternalTemplates(String templateId, Path templateRoot) {
        Path root = templateRoot.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) return List.of();
        Path candidate = root.resolve(templateId).normalize();
        if (!Files.isDirectory(candidate) || !candidate.startsWith(root)) {
            return List.of(); // TEMPLATE_NOT_FOUND
        }
        Path templateDir = candidate;
        try (Stream<Path> stream = Files.walk(templateDir)) {
            List<TemplateFile> files = new ArrayList<>();
            stream.filter(Files::isRegularFile).forEach(file -> {
                String relative = templateDir.relativize(file).toString().replace('\\', '/');
                if ("template.index".equals(relative)) return;
                try {
                    files.add(new TemplateFile(relative, Files.readString(file, StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    throw new IllegalStateException("cannot read template " + file + ": " + e.getMessage(), e);
                }
            });
            return files;
        } catch (IOException e) {
            throw new IllegalStateException("cannot walk template directory " + templateDir + ": " + e.getMessage(), e);
        }
    }

    private static List<TemplateFile> loadClasspathTemplates(String templateId) {
        String base = CLASS_PATH_ROOT + templateId + "/";
        URL directory = Scaffolder.class.getClassLoader().getResource(base);
        if (directory != null && "file".equals(directory.getProtocol())) {
            try {
                Path path = Path.of(directory.toURI());
                return loadExternalTemplates(templateId, path.getParent());
            } catch (Exception ignored) {
                // Fall through to the index-based reader (works in jars).
            }
        }
        List<String> entries = new ArrayList<>();
        byte[] index = readClasspathResource(base + "template.index");
        if (index != null) {
            for (String line : new String(index, StandardCharsets.UTF_8).split("\\R")) {
                String entry = line.trim();
                if (!entry.isEmpty() && !entry.startsWith("#")) entries.add(entry);
            }
        }
        List<TemplateFile> files = new ArrayList<>();
        for (String entry : entries) {
            String relative = entry.replace('\\', '/');
            if (relative.startsWith("/") || relative.contains("..")) continue;
            byte[] content = readClasspathResource(base + relative);
            if (content != null) {
                files.add(new TemplateFile(relative, new String(content, StandardCharsets.UTF_8)));
            }
        }
        return files;
    }

    private static byte[] readClasspathResource(String name) {
        try (InputStream in = Scaffolder.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            in.transferTo(out);
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private static Result conflict(String templateId, String details) {
        return new Result(Outcome.TEMPLATE_CONFLICT, templateId, List.of(), List.of(), details);
    }
}
