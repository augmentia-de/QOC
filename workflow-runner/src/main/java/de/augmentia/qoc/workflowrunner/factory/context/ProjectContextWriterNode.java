package de.augmentia.qoc.workflowrunner.factory.context;

import de.augmentia.qoc.workflowrunner.factory.gate.GateOptions;
import de.augmentia.qoc.workflowrunner.factory.scaffold.Scaffolder;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministischer Node, der eine {@code AGENTS.md} aus Spec und
 * Job-Descriptor rendert und in den Ziel-Workspace schreibt.
 *
 * <p>Modi: {@code CREATE} (Datei darf nicht existieren), {@code CREATE_OR_UPDATE}
 * (überschreibt), {@code MERGE} (nur den Managed-Block ersetzen).</p>
 *
 * <p>Siehe {@code docs/factory/agents-md-projektkontext.md} §9.</p>
 */
public final class ProjectContextWriterNode implements de.augmentia.qoc.workflowrunner.runner.NodeHandler {

    private static final String DEFAULT_TEMPLATE = "project-default";
    private static final String MANAGED_BEGIN = "<!-- qoc:managed:begin -->";
    private static final String MANAGED_END = "<!-- qoc:managed:end -->";
    private static final int DEFAULT_MAX_BYTES = 32 * 1024;

    private static final List<String> REQUIRED_SECTIONS = List.of(
            "## 1. Zweck", "## 2. Stack & Build", "## 3. Repo-Landkarte",
            "## 4. Architektur-Invarianten", "## 5. Harte Gates",
            "## 6. Definition of Done", "## 7. Pointer");

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = GateOptions.from(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Path workspace = GateOptions.workspace(opts);
            String specPath = GateOptions.string(opts, "spec_path", "specPath");
            String templateId = GateOptions.string(opts, "template_id", "templateId");
            if (templateId.isBlank()) templateId = DEFAULT_TEMPLATE;
            String outputPath = GateOptions.string(opts, "output_path", "outputPath");
            if (outputPath.isBlank()) outputPath = "AGENTS.md";
            String mode = GateOptions.string(opts, "mode");
            if (mode.isBlank()) mode = "CREATE";
            String managedBegin = GateOptions.string(opts, "managed_block_begin", "managedBlockBegin");
            if (managedBegin.isBlank()) managedBegin = MANAGED_BEGIN;
            String managedEnd = GateOptions.string(opts, "managed_block_end", "managedBlockEnd");
            if (managedEnd.isBlank()) managedEnd = MANAGED_END;
            int maxBytes = GateOptions.intValue(opts, "max_bytes", DEFAULT_MAX_BYTES);
            if (maxBytes <= 0) maxBytes = DEFAULT_MAX_BYTES;
            String templateRoot = GateOptions.string(opts, "template_root", "templateRoot");
            if (templateRoot.isBlank()) {
                String dataDir = System.getProperty("engine.factory.data-dir", "").trim();
                if (dataDir.isEmpty()) {
                    dataDir = System.getenv().getOrDefault("ENGINE_FACTORY_DATA_DIR", "").trim();
                }
                if (!dataDir.isEmpty()) {
                    Path candidate = Path.of(dataDir, "templates", "agents-md");
                    if (Files.isDirectory(candidate)) templateRoot = candidate.toString();
                }
            }

            // Build variables from args + workflow state.
            Map<String, String> vars = buildVariables(opts, ctx, specPath, templateId);

            // Load template.
            String template = loadTemplate(templateId, templateRoot);
            if (template == null) {
                structured.put("status", "INVALID");
                structured.put("error_code", "ERR_CONTEXT_INVALID");
                structured.put("rationale", "template not found: " + templateId);
                ctx.setNodeOutput(node.id(), structured);
                return NodeResult.failed("ERR_CONTEXT_INVALID",
                        "template not found: " + templateId);
            }

            String rendered = Scaffolder.render(template, vars);

            // Validate size.
            if (rendered.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
                structured.put("status", "INVALID");
                structured.put("error_code", "ERR_CONTEXT_INVALID");
                structured.put("rationale", "rendered AGENTS.md exceeds max_bytes: "
                        + rendered.getBytes(StandardCharsets.UTF_8).length + " > " + maxBytes);
                ctx.setNodeOutput(node.id(), structured);
                return NodeResult.failed("ERR_CONTEXT_INVALID", "AGENTS.md too large");
            }

            // Secret scan (inline, on the rendered content).
            if (containsSecret(rendered)) {
                structured.put("status", "INVALID");
                structured.put("error_code", "ERR_CONTEXT_INVALID");
                structured.put("rationale", "secret detected in rendered AGENTS.md");
                ctx.setNodeOutput(node.id(), structured);
                return NodeResult.failed("ERR_CONTEXT_INVALID", "secret detected");
            }

            // Required sections.
            List<String> missing = new ArrayList<>();
            for (String section : REQUIRED_SECTIONS) {
                if (!rendered.contains(section)) missing.add(section);
            }
            if (!missing.isEmpty()) {
                structured.put("status", "INVALID");
                structured.put("error_code", "ERR_CONTEXT_INVALID");
                structured.put("rationale", "missing sections: " + String.join(", ", missing));
                ctx.setNodeOutput(node.id(), structured);
                return NodeResult.failed("ERR_CONTEXT_INVALID",
                        "missing sections: " + String.join(", ", missing));
            }

            Path target = GateOptions.resolve(workspace, outputPath);

            // Write according to mode.
            String status;
            if (Files.exists(target)) {
                String existing = Files.readString(target, StandardCharsets.UTF_8);
                if ("CREATE".equalsIgnoreCase(mode)) {
                    structured.put("status", "INVALID");
                    structured.put("error_code", "ERR_CONTEXT_INVALID");
                    structured.put("rationale", "target already exists: " + outputPath);
                    ctx.setNodeOutput(node.id(), structured);
                    return NodeResult.failed("ERR_CONTEXT_INVALID", "target exists");
                }
                if ("MERGE".equalsIgnoreCase(mode)) {
                    int beginIdx = existing.indexOf(managedBegin);
                    int endIdx = existing.indexOf(managedEnd);
                    if (beginIdx >= 0 && endIdx > beginIdx) {
                        String merged = existing.substring(0, beginIdx + managedBegin.length())
                                + "\n" + renderedManagedBody(rendered) + "\n"
                                + existing.substring(endIdx);
                        Files.writeString(target, merged, StandardCharsets.UTF_8);
                        status = "WRITTEN";
                    } else {
                        // No managed block: append.
                        Files.writeString(target, existing + "\n" + rendered, StandardCharsets.UTF_8);
                        status = "WRITTEN";
                    }
                } else {
                    // CREATE_OR_UPDATE or default
                    Files.writeString(target, rendered, StandardCharsets.UTF_8);
                    status = "WRITTEN";
                }
            } else {
                Files.writeString(target, rendered, StandardCharsets.UTF_8);
                status = "WRITTEN";
            }

            structured.put("status", status);
            structured.put("path", outputPath);
            structured.put("bytes_written", rendered.getBytes(StandardCharsets.UTF_8).length);
            structured.put("spec_hash", vars.getOrDefault("spec_hash", ""));
            structured.put("template_id", templateId);
            structured.put("sections", REQUIRED_SECTIONS);
            structured.put("spec_path", specPath);
            // Expose the spec text to the surrounding orchestration so a
            // following subworkflow can receive it as its task input. The
            // field is bounded to keep run journals small.
            try {
                if (specPath != null && !specPath.isBlank() && !"inline-spec".equals(specPath)) {
                    Path specFile = GateOptions.resolve(workspace, specPath);
                    if (specFile != null && Files.isRegularFile(specFile)) {
                        String specText = Files.readString(specFile, StandardCharsets.UTF_8);
                        int max = 64 * 1024;
                        structured.put("spec", specText.length() > max
                                ? specText.substring(0, max) : specText);
                    }
                }
            } catch (RuntimeException | IOException ignored) {
                // Spec echo is best-effort; AGENTS.md writing already succeeded.
            }
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult(status, structured);
        } catch (RuntimeException | IOException e) {
            structured.put("status", "INVALID");
            structured.put("error_code", "ERR_CONTEXT_INVALID");
            structured.put("rationale", e.getMessage());
            ctx.setNodeOutput(node.id(), structured);
            return NodeResult.failed("ERR_CONTEXT_INVALID",
                    e.getMessage() == null ? "context write failed" : e.getMessage());
        }
    }

    // ----------------------------------------------------------------
    // Helpers
    // ----------------------------------------------------------------

    private static Map<String, String> buildVariables(Map<String, Object> opts, WorkflowContext ctx,
                                                     String specPath, String templateId) {
        Map<String, String> vars = new LinkedHashMap<>();
        // Defaults
        vars.put("project_name", GateOptions.string(opts, "project_name", "projectName", "service_name", "serviceName"));
        if (vars.get("project_name").isBlank()) vars.put("project_name", "project");
        vars.put("purpose", GateOptions.string(opts, "purpose"));
        vars.put("language", GateOptions.string(opts, "language"));
        if (vars.get("language").isBlank()) vars.put("language", "Java");
        vars.put("java_version", GateOptions.string(opts, "java_version", "javaVersion"));
        if (vars.get("java_version").isBlank()) vars.put("java_version", "21");
        vars.put("framework", GateOptions.string(opts, "framework"));
        if (vars.get("framework").isBlank()) vars.put("framework", "Java");
        vars.put("build_cmd", GateOptions.string(opts, "build_cmd", "buildCmd", "build_command", "buildCommand"));
        if (vars.get("build_cmd").isBlank()) vars.put("build_cmd", "mvn -q -DskipITs package");
        vars.put("test_cmd", GateOptions.string(opts, "test_cmd", "testCmd", "test_command", "testCommand"));
        if (vars.get("test_cmd").isBlank()) vars.put("test_cmd", "mvn verify");
        vars.put("coverage_min", String.valueOf(GateOptions.intValue(opts, "coverage_min", 80)));
        vars.put("modules_table", GateOptions.string(opts, "modules_table", "modulesTable"));
        if (vars.get("modules_table").isBlank()) vars.put("modules_table", "| Pfad | Verantwortung | Owner |\n|---|---|---|\n| `src/main/java` | Implementierung | build |");
        vars.put("architecture_rules", GateOptions.string(opts, "architecture_rules", "architectureRules"));
        if (vars.get("architecture_rules").isBlank()) vars.put("architecture_rules", "- `engine.core` bleibt frei von Quarkus/Jackson/CDI/HTTP.");
        vars.put("gates_table", GateOptions.string(opts, "gates_table", "gatesTable"));
        if (vars.get("gates_table").isBlank()) vars.put("gates_table", "| Gate | Schwellenwert |\n|---|---|\n| Tests | grün |\n| Coverage | ≥ 80 % |");
        vars.put("definition_of_done", GateOptions.string(opts, "definition_of_done", "definitionOfDone"));
        if (vars.get("definition_of_done").isBlank()) vars.put("definition_of_done", "- Build + Tests grün.\n- Doku/Spec bei Semantikänderung aktualisiert.");
        vars.put("pointers", GateOptions.string(opts, "pointers"));
        if (vars.get("pointers").isBlank()) vars.put("pointers", "- Architektur: `.ai/ARCHITECTURE.md`\n- Fakten: `.ai/FACTS.md`");
        vars.put("security", GateOptions.string(opts, "security"));
        if (vars.get("security").isBlank()) vars.put("security", "- Keine Secrets in Code/Config/Logs.");
        vars.put("spec_ref", GateOptions.string(opts, "spec_ref", "specRef", "spec_path", "specPath"));
        if (vars.get("spec_ref").isBlank()) vars.put("spec_ref", specPath);
        vars.put("spec_hash", GateOptions.string(opts, "spec_hash", "specHash"));
        if (vars.get("spec_hash").isBlank()) vars.put("spec_hash", "sha256:pending");
        vars.put("generated_at", Instant.now().toString());
        vars.put("template_id", templateId);

        // Pull structured fields from validated_job_descriptor if present in state.
        Object vjd = ctx.getState("validated_job_descriptor");
        if (vjd instanceof Map<?, ?> m) {
            if (vars.get("purpose").isBlank()) {
                Object p = m.get("purpose");
                if (p != null) vars.put("purpose", String.valueOf(p));
            }
            if (vars.get("framework").isBlank() || "Java".equals(vars.get("framework"))) {
                Object f = m.get("framework");
                if (f != null) vars.put("framework", String.valueOf(f));
            }
            Object tr = m.get("architecture_template_id");
            if (tr != null && !String.valueOf(tr).isBlank()) vars.put("template_id", String.valueOf(tr));
            Object sr = m.get("service_spec_ref");
            if (sr != null && !String.valueOf(sr).isBlank()) vars.put("spec_ref", String.valueOf(sr));
        }
        if (vars.get("purpose").isBlank()) vars.put("purpose", "Software-Factory-Projekt.");

        return vars;
    }

    private static String loadTemplate(String templateId, String templateRoot) {
        // 1) External template root.
        if (templateRoot != null && !templateRoot.isBlank()) {
            try {
                Path p = Path.of(templateRoot).resolve(templateId + ".md.tmpl");
                if (Files.isRegularFile(p)) return Files.readString(p, StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }
        // 2) Classpath.
        String cp = "/templates/agents-md/" + templateId + ".md.tmpl";
        try (InputStream in = ProjectContextWriterNode.class.getResourceAsStream(cp)) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {}
        // 3) Fallback.
        if (!DEFAULT_TEMPLATE.equals(templateId)) {
            return loadTemplate(DEFAULT_TEMPLATE, templateRoot);
        }
        return null;
    }

    private static String renderedManagedBody(String rendered) {
        int begin = rendered.indexOf(MANAGED_BEGIN);
        int end = rendered.indexOf(MANAGED_END);
        if (begin >= 0 && end > begin) {
            return rendered.substring(begin + MANAGED_BEGIN.length(), end).trim();
        }
        return rendered.trim();
    }

    private static boolean containsSecret(String text) {
        if (text == null) return false;
        if (text.contains("-----BEGIN") && text.contains("PRIVATE KEY-----")) return true;
        if (java.util.regex.Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b").matcher(text).find()) return true;
        if (java.util.regex.Pattern.compile("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b").matcher(text).find()) return true;
        return false;
    }
}