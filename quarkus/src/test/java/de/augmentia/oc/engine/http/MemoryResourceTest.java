package de.augmentia.oc.engine.http;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

@QuarkusTest
@TestProfile(MemoryResourceTest.Profile.class)
class MemoryResourceTest {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-memory-resource-test");

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            try {
                Files.createDirectories(WORKSPACE);
            } catch (IOException ignored) {
                // best effort
            }
            Map<String, String> overrides = new HashMap<>();
            overrides.put("engine.storage", "memory");
            overrides.put("engine.workspace", WORKSPACE.toString());
            overrides.put("engine.memory.enabled", "true");
            overrides.put("engine.memory.backend", "memory");
            overrides.put("engine.memory.max-facts", "100");
            overrides.put("engine.memory.max-tier", "0");
            overrides.put("engine.memory.conflict-policy", "multi-value");
            overrides.put("engine.recovery.enabled", "false");
            overrides.put("engine.provider.scripted", "true");
            overrides.put("engine.llm-log.enabled", "false");
            overrides.put("quarkus.datasource.jdbc.url", "");
            overrides.put("quarkus.datasource.devservices.enabled", "false");
            overrides.put("quarkus.flyway.enabled", "false");
            return overrides;
        }
    }

    @Test
    void createsListsExportsAndDeletesFacts() {
        String factId = given().contentType(ContentType.JSON)
                .body(Map.of(
                        "entity", "Quarkus-Api",
                        "relation", "version",
                        "value", "3.40",
                        "provenance", List.of("file:pom.xml#L21"),
                        "tags", List.of("build", "java"),
                        "confidence", 0.9))
                .post("/api/memory/facts")
                .then().statusCode(201)
                .body("data.entity", equalTo("Quarkus-Api"))
                .body("data.factId", not(equalTo("")))
                .body("data.tags", hasItem("java"))
                .extract().path("data.factId");

        given().get("/api/memory/facts?entity=Quarkus-Api")
                .then().statusCode(200)
                .body("scope", containsString("ws_"))
                .body("data.size()", equalTo(1))
                .body("data[0].factId", equalTo(factId));

        given().get("/api/memory/export")
                .then().statusCode(200)
                .body("schema", equalTo("qoc.memory.export/v1"))
                .body("data.factId", hasItem(factId));

        given().delete("/api/memory/facts/" + factId)
                .then().statusCode(200)
                .body("deleted", equalTo(factId));

        given().get("/api/memory/facts?entity=Quarkus-Api")
                .then().statusCode(200)
                .body("data.size()", equalTo(0));
    }

    @Test
    void retiresFactsAndExposesTheAudit() {
        String factId = given().contentType(ContentType.JSON)
                .body(Map.of("entity", "Quarkus-Retire", "relation", "version", "value", "3.40"))
                .post("/api/memory/facts")
                .then().statusCode(201)
                .extract().path("data.factId");

        given().contentType(ContentType.JSON)
                .body(Map.of("reason", "superseded", "supersededBy", "newer"))
                .post("/api/memory/facts/" + factId + "/retire")
                .then().statusCode(200)
                .body("retired", equalTo(factId));

        given().get("/api/memory/facts?entity=Quarkus-Retire")
                .then().statusCode(200)
                .body("data.size()", equalTo(0));

        given().get("/api/memory/retirements")
                .then().statusCode(200)
                .body("data.factId", hasItem(factId))
                .body("data.reason", hasItem("superseded"))
                .body("data.supersededBy", hasItem("newer"));
    }

    @Test
    void multiValuePolicyKeepsParallelValues() {
        given().contentType(ContentType.JSON)
                .body(Map.of("entity", "Quarkus-Multi", "relation", "version", "value", "3.40"))
                .post("/api/memory/facts")
                .then().statusCode(201);
        given().contentType(ContentType.JSON)
                .body(Map.of("entity", "Quarkus-Multi", "relation", "version", "value", "3.41"))
                .post("/api/memory/facts")
                .then().statusCode(201);

        given().get("/api/memory/facts?entity=Quarkus-Multi")
                .then().statusCode(200)
                .body("data.size()", equalTo(2));
    }

    @Test
    void exposesMemoryDiff() {
        given().contentType(ContentType.JSON)
                .body(Map.of("entity", "Quarkus-Diff", "relation", "version", "value", "3.40"))
                .post("/api/memory/facts")
                .then().statusCode(201);

        String since = java.time.Instant.now().minusSeconds(60).toString();
        given().get("/api/memory/diff?since=" + since)
                .then().statusCode(200)
                .body("added.entity", hasItem("Quarkus-Diff"));
    }

    @Test
    void importsMarkdownAndRunsTierZeroExtraction() {
        given().contentType(ContentType.JSON)
                .body(Map.of("text", "- Quarkus-Markdown: version = 3.40", "source", "AGENTS.md"))
                .post("/api/memory/import-markdown")
                .then().statusCode(200)
                .body("imported", equalTo(1));

        given().contentType(ContentType.JSON)
                .body(Map.of("text", "- Quarkus-Extracted: version = 3.40",
                        "source", "session", "tier", 0))
                .post("/api/memory/extract")
                .then().statusCode(200)
                .body("extracted", equalTo(1));

        given().get("/api/memory/facts?entity=Quarkus-Markdown")
                .then().statusCode(200)
                .body("data.size()", equalTo(1));
        given().get("/api/memory/facts?entity=Quarkus-Extracted")
                .then().statusCode(200)
                .body("data.size()", equalTo(1));
    }

    @Test
    void importsFacts() {
        List<Map<String, Object>> facts = List.of(
                Map.of("entity", "Java-Import", "relation", "version", "value", "21"),
                Map.of("entity", "Quarkus-Import", "relation", "version", "value", "3.40"));

        given().contentType(ContentType.JSON)
                .body(facts)
                .post("/api/memory/import")
                .then().statusCode(200)
                .body("imported", equalTo(2));

        given().get("/api/memory/facts")
                .then().statusCode(200)
                .body("data.entity", hasItem("Java-Import"))
                .body("data.entity", hasItem("Quarkus-Import"));
    }
}
