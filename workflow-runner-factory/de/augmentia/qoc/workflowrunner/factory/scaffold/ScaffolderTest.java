package de.augmentia.qoc.workflowrunner.factory.scaffold;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ScaffolderTest {

    @TempDir
    Path temp;

    @Test
    void rendersExternalTemplateIntoWorkspace() throws Exception {
        Path templates = temp.resolve("templates");
        Path template = templates.resolve("service");
        Path source = template.resolve("src/main/java/{{basePackagePath}}/App.java.tmpl");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package {{base_package}};\n// {{service_name}} {{quarkus_version}}\n");
        Files.writeString(template.resolve("README.md"), "# {{service_name}}\n");
        Path workspace = temp.resolve("workspace");
        Files.createDirectories(workspace);

        Scaffolder.Result result = new Scaffolder().scaffold(workspace, "service", "orders",
                "com.example.orders", Map.of("quarkus_version", "3.99"), templates);

        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());
        assertTrue(result.scaffoldedFiles().contains("README.md"));
        assertTrue(result.scaffoldedFiles().contains("src/main/java/com/example/orders/App.java"));
        assertEquals("package com.example.orders;\n// orders 3.99\n",
                Files.readString(workspace.resolve("src/main/java/com/example/orders/App.java")));
        assertEquals("# orders\n", Files.readString(workspace.resolve("README.md")));
        assertEquals(3, result.initialArchunitRules().size());
    }

    @Test
    void templateConflictDoesNotWriteAnything() throws Exception {
        Path templates = temp.resolve("templates");
        Path template = templates.resolve("service");
        Files.createDirectories(template);
        Files.writeString(template.resolve("README.md"), "# {{service_name}}\n");
        Files.writeString(template.resolve("pom.xml.tmpl"), "<project/>\n");
        Path workspace = temp.resolve("workspace");
        Files.createDirectories(workspace);
        Files.writeString(workspace.resolve("pom.xml"), "existing\n");

        Scaffolder.Result result = new Scaffolder().scaffold(workspace, "service", "orders",
                "com.example.orders", Map.of(), templates);

        assertEquals(Scaffolder.Outcome.TEMPLATE_CONFLICT, result.outcome());
        assertEquals("existing\n", Files.readString(workspace.resolve("pom.xml")));
        assertFalse(Files.exists(workspace.resolve("README.md")));
        assertTrue(result.conflictDetails().contains("pom.xml"));
    }

    @Test
    void builtInQuarkusTemplateIsAvailableOnClasspath() throws Exception {
        Path workspace = temp.resolve("workspace");
        Files.createDirectories(workspace);

        Scaffolder.Result result = new Scaffolder().scaffold(workspace, "quarkus-service",
                "orders", "com.example.orders", Map.of());

        assertEquals(Scaffolder.Outcome.SCAFFOLDED, result.outcome());
        assertTrue(result.scaffoldedFiles().contains("pom.xml"));
        assertTrue(result.scaffoldedFiles().contains("src/main/java/com/example/orders/Application.java"));
        assertTrue(Files.readString(workspace.resolve("pom.xml")).contains("com.example.orders"));
        assertTrue(Files.readString(workspace.resolve("README.md")).contains("orders"));
    }

    @Test
    void renderLeavesUnknownPlaceholderUntouched() {
        assertEquals("hello {{unknown}}", Scaffolder.render("hello {{unknown}}", Map.of("known", "x")));
    }
}
