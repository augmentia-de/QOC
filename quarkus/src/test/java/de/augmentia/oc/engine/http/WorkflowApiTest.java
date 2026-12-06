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
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

/**
 * Exercises the workflow API against the heap-backed profile: the workflow
 * specification lives in memory and the run state is reconstructed from the
 * engine journal.
 */
@QuarkusTest
@TestProfile(WorkflowApiTest.Profile.class)
class WorkflowApiTest {

    private static final Path WORKSPACE = Path.of(
            System.getProperty("java.io.tmpdir"), "qoc-workflow-api-test");

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            try {
                Files.createDirectories(WORKSPACE);
            } catch (IOException ignored) {
                // The test workspace is best effort; the engine can create it.
            }
            Map<String, String> overrides = new HashMap<>();
            overrides.put("engine.storage", "memory");
            overrides.put("engine.recovery.enabled", "false");
            overrides.put("engine.provider.scripted", "true");
            overrides.put("engine.workspace", WORKSPACE.toString());
            overrides.put("engine.llm-log.enabled", "false");
            overrides.put("engine.workflow.storage", "memory");
            overrides.put("engine.workflow.recovery.enabled", "false");
            overrides.put("quarkus.datasource.jdbc.url", "");
            overrides.put("quarkus.datasource.devservices.enabled", "false");
            overrides.put("quarkus.flyway.enabled", "false");
            return overrides;
        }
    }

    @Test
    void runsAWorkflowAndReadsRunStateFromTheJournal() {
        Map<String, Object> workflow = workflow("wf-test");

        given().contentType(ContentType.JSON)
                .body(workflow)
                .put("/api/workflows/wf-test")
                .then().statusCode(200)
                .body("id", equalTo("wf-test"));

        String runId = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", workflow, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("valid", equalTo(true))
                .body("runId", not(equalTo("")))
                .body("finish", equalTo("COMPLETED"))
                .body("failed", equalTo(false))
                .extract().path("runId");

        given().get("/api/workflows/runs/" + runId)
                .then().statusCode(200)
                .body("runId", equalTo(runId))
                .body("workflowId", equalTo("wf-test"))
                .body("status", equalTo("COMPLETED"))
                .body("completedNodes", hasItem("start"))
                .body("completedNodes", hasItem("end"))
                .body("resumable", equalTo(false));

        given().get("/api/workflows/runs")
                .then().statusCode(200)
                .body("runs[0].runId", equalTo(runId));

        given().contentType(ContentType.JSON)
                .body(Map.of("decision", "approve"))
                .post("/api/workflows/runs/" + runId + "/resume")
                .then().statusCode(409);

        given().get("/api/workflows/wf-test/versions")
                .then().statusCode(200)
                .body("versions.size()", equalTo(1));

        given().get("/api/workflows/wf-test")
                .then().statusCode(200)
                .body("id", equalTo("wf-test"));
    }

    @Test
    void adHocRunDoesNotOverwriteStoredWorkflow() {
        Map<String, Object> stored = workflow("wf-no-overwrite");
        given().contentType(ContentType.JSON)
                .body(stored)
                .put("/api/workflows/wf-no-overwrite")
                .then().statusCode(200);

        Map<String, Object> inline = new HashMap<>(stored);
        inline.put("name", "OVERWRITTEN BY RUN");
        given().contentType(ContentType.JSON)
                .body(Map.of("workflow", inline, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("valid", equalTo(true));

        given().get("/api/workflows/wf-no-overwrite")
                .then().statusCode(200)
                .body("name", not(equalTo("OVERWRITTEN BY RUN")));
    }

    @Test
    void runsAgentNodeAndLinksTheChildSession() {
        Map<String, Object> workflow = workflowWithAgent("wf-agent-test");

        String runId = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", workflow, "input", "hello agent"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("valid", equalTo(true))
                .body("finish", equalTo("COMPLETED"))
                .extract().path("runId");

        String childSessionId = given().get("/api/workflows/runs/" + runId)
                .then().statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("completedNodes", hasItem("agent"))
                .body("nodeSessions.agent", not(equalTo("")))
                .extract().path("nodeSessions.agent");

        org.assertj.core.api.Assertions.assertThat(childSessionId).isNotEqualTo(runId);
    }

    @Test
    void terminatesAPausedRunAndBlocksResume() {
        Map<String, Object> workflow = Map.of(
                "id", "wf-terminate-test",
                "name", "Terminate Test",
                "version", "1.0.0",
                "status", "draft",
                "nodes", List.of(
                        Map.of("id", "start", "type", "start"),
                        Map.of("id", "hitl", "type", "hitl"),
                        Map.of("id", "end", "type", "end")),
                "edges", List.of(
                        Map.of("id", "e1", "source", "start", "target", "hitl"),
                        Map.of("id", "e2", "source", "hitl", "target", "end")),
                "agents", List.of());

        given().contentType(ContentType.JSON)
                .body(workflow)
                .put("/api/workflows/wf-terminate-test")
                .then().statusCode(200);

        String runId = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", workflow, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("finish", equalTo("PAUSED"))
                .extract().path("runId");

        given().post("/api/workflows/runs/" + runId + "/terminate")
                .then().statusCode(200)
                .body("terminated", equalTo(true))
                .body("affected", hasItem(runId));

        given().get("/api/workflows/runs/" + runId)
                .then().statusCode(200)
                .body("status", equalTo("TERMINATED"))
                .body("resumable", equalTo(false));

        given().contentType(ContentType.JSON)
                .body(Map.of("decision", "approve"))
                .post("/api/workflows/runs/" + runId + "/resume")
                .then().statusCode(409);
    }

    @Test
    void exportsPortableWorkflowDocument() {
        Map<String, Object> workflow = workflow("wf-document");
        given().contentType(ContentType.JSON)
                .body(workflow)
                .put("/api/workflows/wf-document")
                .then().statusCode(200);

        given().get("/api/workflows/wf-document/document")
                .then().statusCode(200)
                .body("format", equalTo("qoc.workflow"))
                .body("schemaVersion", equalTo(1))
                .body("workflow.id", equalTo("wf-document"))
                .body("contentHash", not(equalTo("")));
    }

    @Test
    void importsPortableWorkflowDocument() {
        Map<String, Object> workflow = workflow("wf-imported");
        given().contentType(ContentType.JSON)
                .body(workflow)
                .put("/api/workflows/wf-imported")
                .then().statusCode(200);

        Map<String, Object> document = given()
                .get("/api/workflows/wf-imported/document")
                .then().statusCode(200)
                .extract().as(Map.class);

        given().delete("/api/workflows/wf-imported")
                .then().statusCode(200);

        given().contentType(ContentType.JSON)
                .body(document)
                .post("/api/workflows/import-document")
                .then().statusCode(201)
                .body("workflow.id", equalTo("wf-imported"));

        given().get("/api/workflows/wf-imported")
                .then().statusCode(200)
                .body("id", equalTo("wf-imported"));
    }

    @Test
    void pausesAndResumesWorkflowHitlWithDecision() {
        Map<String, Object> workflow = hitlWorkflow("wf-hitl-approve");
        given().contentType(ContentType.JSON)
                .body(workflow)
                .put("/api/workflows/wf-hitl-approve")
                .then().statusCode(200);

        String runId = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", workflow, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("finish", equalTo("PAUSED"))
                .extract().path("runId");

        given().get("/api/workflows/runs/" + runId)
                .then().statusCode(200)
                .body("status", equalTo("PAUSED"))
                .body("pausedNodeId", equalTo("hitl"))
                .body("currentNodeId", equalTo("start"));

        List<Map<String, Object>> tasks = given().get("/api/hitl/tasks")
                .then().statusCode(200)
                .extract().path("tasks");
        org.assertj.core.api.Assertions.assertThat(tasks).anySatisfy(task -> {
            org.assertj.core.api.Assertions.assertThat(task.get("runId")).isEqualTo(runId);
            org.assertj.core.api.Assertions.assertThat(task.get("nodeId")).isEqualTo("hitl");
            org.assertj.core.api.Assertions.assertThat(task.get("title")).isEqualTo("Approve me");
        });

        given().contentType(ContentType.JSON)
                .body(Map.of("decision", "approve", "feedback", "looks good"))
                .post("/api/hitl/tasks/" + runId + "/decision")
                .then().statusCode(200)
                .body("finish", equalTo("COMPLETED"));

        given().get("/api/workflows/runs/" + runId)
                .then().statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("completedNodes", hasItem("hitl"))
                .body("resumable", equalTo(false));
    }

    @Test
    void hitlWithoutDecisionPausesAgain() {
        Map<String, Object> workflow = hitlWorkflow("wf-hitl-no-decision");
        given().contentType(ContentType.JSON)
                .body(workflow)
                .put("/api/workflows/wf-hitl-no-decision")
                .then().statusCode(200);

        String runId = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", workflow, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("finish", equalTo("PAUSED"))
                .extract().path("runId");

        given().contentType(ContentType.JSON)
                .body(Map.of())
                .post("/api/workflows/runs/" + runId + "/resume")
                .then().statusCode(200)
                .body("finish", equalTo("PAUSED"));

        given().get("/api/workflows/runs/" + runId)
                .then().statusCode(200)
                .body("status", equalTo("PAUSED"))
                .body("pausedNodeId", equalTo("hitl"));
    }

    @Test
    void hitlContinueCompletesAndRejectFails() {
        Map<String, Object> continueWorkflow = hitlWorkflow("wf-hitl-continue");
        given().contentType(ContentType.JSON)
                .body(continueWorkflow)
                .put("/api/workflows/wf-hitl-continue")
                .then().statusCode(200);

        String continueRun = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", continueWorkflow, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("finish", equalTo("PAUSED"))
                .extract().path("runId");

        given().contentType(ContentType.JSON)
                .body(Map.of("decision", "continue"))
                .post("/api/hitl/tasks/" + continueRun + "/decision")
                .then().statusCode(200)
                .body("finish", equalTo("COMPLETED"));

        Map<String, Object> rejectWorkflow = hitlWorkflow("wf-hitl-reject");
        given().contentType(ContentType.JSON)
                .body(rejectWorkflow)
                .put("/api/workflows/wf-hitl-reject")
                .then().statusCode(200);

        String rejectRun = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", rejectWorkflow, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("finish", equalTo("PAUSED"))
                .extract().path("runId");

        given().contentType(ContentType.JSON)
                .body(Map.of("decision", "rejected", "feedback", "no"))
                .post("/api/hitl/tasks/" + rejectRun + "/decision")
                .then().statusCode(200)
                .body("failed", equalTo(true));

        given().get("/api/workflows/runs/" + rejectRun)
                .then().statusCode(200)
                .body("status", equalTo("FAILED"))
                .body("resumable", equalTo(true));
    }

    @Test
    void hitlReworkEmitsReworkStatusAndTracksCount() {
        Map<String, Object> workflow = hitlWorkflow("wf-hitl-rework");
        given().contentType(ContentType.JSON)
                .body(workflow)
                .put("/api/workflows/wf-hitl-rework")
                .then().statusCode(200);

        String runId = given().contentType(ContentType.JSON)
                .body(Map.of("workflow", workflow, "input", "hello"))
                .post("/api/workflows/run")
                .then().statusCode(200)
                .body("finish", equalTo("PAUSED"))
                .extract().path("runId");

        given().contentType(ContentType.JSON)
                .body(Map.of("decision", "rework", "feedback", "improve it"))
                .post("/api/hitl/tasks/" + runId + "/decision")
                .then().statusCode(200)
                .body("finish", equalTo("COMPLETED"));

        given().get("/api/workflows/runs/" + runId)
                .then().statusCode(200)
                .body("nodeOutputs.hitl.status", equalTo("REWORK"))
                .body("workflowState.rework_count", equalTo(1));
    }

    @Test
    void rejectsInvalidWorkflow() {
        given().contentType(ContentType.JSON)
                .body(Map.of("workflow", Map.of("id", "broken", "nodes", List.of())))
                .post("/api/workflows/run")
                .then().statusCode(400)
                .body("valid", equalTo(false));
    }

    private static Map<String, Object> hitlWorkflow(String id) {
        return Map.of(
                "id", id,
                "name", "HITL Test",
                "version", "1.0.0",
                "status", "draft",
                "nodes", List.of(
                        Map.of("id", "start", "type", "start"),
                        Map.of("id", "hitl", "type", "hitl", "data", Map.of(
                                "title", "Approve me",
                                "assignee", "human",
                                "maxIterations", 2,
                                "reworkTarget", "start")),
                        Map.of("id", "end", "type", "end")),
                "edges", List.of(
                        Map.of("id", "e1", "source", "start", "target", "hitl"),
                        Map.of("id", "e2", "source", "hitl", "target", "end")),
                "agents", List.of());
    }

    private static Map<String, Object> workflowWithAgent(String id) {
        return Map.of(
                "id", id,
                "name", "Agent Workflow",
                "version", "1.0.0",
                "status", "draft",
                "nodes", List.of(
                        Map.of("id", "start", "type", "start"),
                        Map.of("id", "agent", "type", "agent", "data", Map.of("agentRef", "a1")),
                        Map.of("id", "end", "type", "end")),
                "edges", List.of(
                        Map.of("id", "e1", "source", "start", "target", "agent"),
                        Map.of("id", "e2", "source", "agent", "target", "end")),
                "agents", List.of(
                        Map.of("id", "a1", "name", "Helper", "version", "1.0.0",
                                "systemPrompt", "You are a test helper.")));
    }

    private static Map<String, Object> workflow(String id) {
        return Map.of(
                "id", id,
                "name", "Test Workflow",
                "version", "1.0.0",
                "status", "draft",
                "nodes", List.of(
                        Map.of("id", "start", "type", "start"),
                        Map.of("id", "end", "type", "end")),
                "edges", List.of(
                        Map.of("id", "e1", "source", "start", "target", "end")),
                "agents", List.of());
    }
}
