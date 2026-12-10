package de.augmentia.qoc.host;

import de.augmentia.oc.engine.core.model.ApprovalResult;
import de.augmentia.oc.engine.core.model.PermissionRequestId;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.WebApprovalSource;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Ported from the Quarkus host: the engine boots with in-memory storage ports.
 * The Spring host still has its data source; the engine does not use it in
 * memory mode.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.storage=memory",
        "engine.recovery.enabled=false",
        "engine.provider.scripted=true",
        "engine.preflight.enabled=false",
        "engine.workspace=${java.io.tmpdir}/qoc-memory-mode-test",
        "engine.instructions.enabled=true",
        "engine.revert.snapshot.enabled=true",
        "engine.llm-log.enabled=false"
})
class MemoryModeTest extends SpringHttpTestSupport {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-memory-mode-test");

    @Autowired
    WebApprovalSource approvals;

    @BeforeAll
    static void setupWorkspace() throws IOException {
        Files.createDirectories(WORKSPACE.resolve("src"));
        Files.writeString(WORKSPACE.resolve("AGENTS.md"), "# Memory mode\n");
    }

    @Test
    void startsWithoutDatabaseAndReportsReady() {
        given().get("/api/health/live")
                .then().statusCode(200)
                .body("status", equalTo("UP"));
        given().get("/api/health/ready")
                .then().statusCode(200)
                .body("status", equalTo("UP"));
    }

    @Test
    void promptRunsOnInMemoryStorage() {
        String id = given()
                .contentType(ContentType.JSON)
                .post("/api/session")
                .then().statusCode(200)
                .extract().path("id");

        given()
                .contentType(ContentType.JSON)
                .body(Map.of("text", "Hallo Memory"))
                .post("/api/session/" + id + "/prompt")
                .then().statusCode(200)
                .body("outcome", equalTo("COMPLETED"));

        given().get("/api/session/" + id + "/messages")
                .then().statusCode(200)
                .body(org.hamcrest.Matchers.containsString("Hallo Memory"));
    }

    @Test
    void approvalsResolveWithoutPersistence() throws Exception {
        SessionId session = SessionId.create();
        PermissionRequestId request = PermissionRequestId.create();
        CompletableFuture<ApprovalResult> result = CompletableFuture.supplyAsync(
                () -> approvals.request(request, session, "shell", "test"));

        for (int i = 0; i < 100 && !approvals.hasPending(session.value(), request.value()); i++) {
            Thread.sleep(10);
        }
        assertThat(approvals.hasPending(session.value(), request.value())).isTrue();
        assertThat(approvals.resolve(session.value(), request.value(), new ApprovalResult.Approved()))
                .isTrue();
        assertThat(result.get(5, TimeUnit.SECONDS)).isInstanceOf(ApprovalResult.Approved.class);
    }
}
