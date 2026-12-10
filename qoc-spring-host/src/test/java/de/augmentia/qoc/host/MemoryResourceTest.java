package de.augmentia.qoc.host;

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

@org.springframework.boot.test.context.SpringBootTest(
        webEnvironment = org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "engine.storage=memory",
                "engine.workspace=${java.io.tmpdir}/qoc-memory-resource-test",
                "engine.memory.enabled=true",
                "engine.memory.backend=memory",
                "engine.memory.max-facts=100",
                "engine.memory.max-tier=0",
                "engine.memory.conflict-policy=multi-value",
                "engine.recovery.enabled=false",
                "engine.provider.scripted=true",
                "engine.llm-log.enabled=false"
        })
class MemoryResourceTest extends SpringHttpTestSupport {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-memory-resource-test");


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
