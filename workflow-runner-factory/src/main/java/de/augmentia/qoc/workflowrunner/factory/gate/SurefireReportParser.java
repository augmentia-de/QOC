package de.augmentia.qoc.workflowrunner.factory.gate;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses Maven Surefire JUnit XML reports into a structured summary.
 */
public final class SurefireReportParser {

    private SurefireReportParser() {}

    public record TestSummary(int tests, int failures, int errors, int skipped,
                              List<String> failedTests, List<String> diagnostics) {
        public TestSummary {
            failedTests = failedTests == null ? List.of() : List.copyOf(failedTests);
            diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        }
    }

    public static TestSummary parse(Path reportsDir) {
        int tests = 0, failures = 0, errors = 0, skipped = 0;
        List<String> failedTests = new ArrayList<>();
        List<String> diagnostics = new ArrayList<>();
        if (reportsDir == null || !Files.isDirectory(reportsDir)) {
            return new TestSummary(tests, failures, errors, skipped, failedTests, diagnostics);
        }
        List<Path> xmlFiles = new ArrayList<>();
        try (var stream = Files.walk(reportsDir)) {
            stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".xml"))
                    .forEach(xmlFiles::add);
        } catch (Exception e) {
            diagnostics.add("cannot walk reports dir: " + e.getMessage());
            return new TestSummary(tests, failures, errors, skipped, failedTests, diagnostics);
        }
        for (Path file : xmlFiles) {
            try {
                DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                DocumentBuilder builder = factory.newDocumentBuilder();
                org.w3c.dom.Document doc = builder.parse(file.toFile());
                org.w3c.dom.NodeList suites = doc.getElementsByTagName("testsuite");
                for (int i = 0; i < suites.getLength(); i++) {
                    org.w3c.dom.Element suite = (org.w3c.dom.Element) suites.item(i);
                    tests += intAttr(suite, "tests");
                    failures += intAttr(suite, "failures");
                    errors += intAttr(suite, "errors");
                    skipped += intAttr(suite, "skipped");
                }
                org.w3c.dom.NodeList cases = doc.getElementsByTagName("testcase");
                for (int i = 0; i < cases.getLength(); i++) {
                    org.w3c.dom.Element tc = (org.w3c.dom.Element) cases.item(i);
                    String name = tc.getAttribute("classname") + "#" + tc.getAttribute("name");
                    if (tc.getElementsByTagName("failure").getLength() > 0) failedTests.add(name + " (failure)");
                    if (tc.getElementsByTagName("error").getLength() > 0) failedTests.add(name + " (error)");
                }
            } catch (Exception e) {
                diagnostics.add("cannot parse " + file.getFileName() + ": " + e.getMessage());
            }
        }
        return new TestSummary(tests, failures, errors, skipped, failedTests, diagnostics);
    }

    private static int intAttr(org.w3c.dom.Element element, String name) {
        String value = element.getAttribute(name);
        if (value == null || value.isBlank()) return 0;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}