package de.augmentia.oc.engine.http;

import com.sun.net.httpserver.HttpServer;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproduces the EGM gate flow end to end: the model asks a structured
 * question through the {@code question} tool, the turn pauses, the reply
 * arrives over HTTP, and the resumed turn must complete with the answer
 * visible to the model.
 *
 * <p>This is the integration level the EGM adapter depends on; engine-level
 * tests cover only the synchronous inline answer source.</p>
 */
@QuarkusTest
@TestProfile(QuestionResumeE2ETest.Profile.class)
class QuestionResumeE2ETest {

    static final Path WORKSPACE = Path.of("/tmp/qoc-question-e2e-workspace");

    public static class Profile implements QuarkusTestProfile {

        private static final HttpServer SERVER = server();
        private static final java.nio.file.Path GLOBAL_SETTINGS = writeGlobalSettings();

        /**
         * The gate agent with the question tool in its toolset. Loaded via
         * engine.settings.global because workspace settings.json loading is
         * not guaranteed in tests (SkillLoadingE2ETest uses the same path).
         */
        private static java.nio.file.Path writeGlobalSettings() {
            try {
                java.nio.file.Path file = java.nio.file.Files.createTempFile(
                        "qoc-question-e2e-settings", ".json");
                java.nio.file.Files.writeString(file, """
                        {
                          "agents": [
                            {
                              "name": "gate",
                              "system": "You are a gate agent. Ask the user before proceeding.",
                              "maxSteps": 8,
                              "tools": { "allow": ["read", "question"], "deny": [] },
                              "permissions": [ { "action": "*", "resource": "*", "effect": "allow" } ]
                            }
                          ]
                        }
                        """);
                file.toFile().deleteOnExit();
                return file;
            } catch (java.io.IOException e) {
                throw new IllegalStateException("cannot create global settings", e);
            }
        }

        private static HttpServer server() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                server.createContext("/v1/chat/completions", exchange -> {
                    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    String resp = FakeLlm.respond(body);
                    byte[] response = resp.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                    exchange.close();
                });
                server.start();
                return server;
            } catch (IOException e) {
                throw new IllegalStateException("cannot start fake LLM server", e);
            }
        }

        /**
         * The {@code engine-only} configuration profile ships exactly the
         * build-time setup this test needs: the question addon is enabled
         * and workflows are disabled (application.properties lines 348-351).
         */
        @Override
        public String getConfigProfile() {
            return "engine-only";
        }

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "engine.provider.scripted", "false",
                    "engine.provider.url", "http://127.0.0.1:" + SERVER.getAddress().getPort()
                            + "/v1/chat/completions",
                    "engine.provider.api-key", "test",
                    "engine.workspace", WORKSPACE.toString(),
                    "engine.settings.global", GLOBAL_SETTINGS.toString(),
                    "engine.instructions.enabled", "false",
                    "engine.addon.question.enabled", "true",
                    "engine.question.timeout-seconds", "300");
        }
    }

    @BeforeAll
    static void setupWorkspace() throws Exception {
        if (Files.exists(WORKSPACE)) {
            deleteRecursively(WORKSPACE);
        }
        Files.createDirectories(WORKSPACE);
        Files.writeString(WORKSPACE.resolve("settings.json"), """
                {
                  "agents": [
                    {
                      "name": "gate",
                      "system": "You are a gate agent. Ask the user before proceeding.",
                      "maxSteps": 8,
                      "tools": { "allow": ["read", "question"], "deny": [] },
                      "permissions": [ { "action": "*", "resource": "*", "effect": "allow" } ]
                    }
                  ]
                }
                """);
    }

    @Test
    void questionPauseReplyResumeCompletesTheTurn() {
        String session = createSession("gate");

        // First turn: the model asks a structured question and the turn pauses.
        String outcome = given()
                .contentType("application/json")
                .body(Map.of("text", "Start the gated workflow"))
                .post("/api/session/" + session + "/prompt")
                .then().statusCode(200)
                .extract().path("outcome");
        assertThat(outcome).isEqualTo("PAUSED");

        // The pending question is visible over HTTP with its options.
        var pending = given()
                .get("/api/session/" + session + "/question")
                .then().statusCode(200)
                .extract();
        String questionId = pending.path("id");
        assertThat(questionId).isNotBlank();
        String questionText = pending.path("questions[0].question");
        assertThat(questionText).isEqualTo("Proceed?");
        List<String> labels = pending.path("questions[0].options.label");
        assertThat(labels).containsExactly("Yes", "No");

        // The reply resolves the question and wakes the paused run.
        given()
                .contentType("application/json")
                .body(Map.of("selected", List.of("Yes"), "text", "because the design is approved"))
                .post("/api/session/" + session + "/question/" + questionId + "/reply")
                .then().statusCode(200)
                .body("ok", org.hamcrest.Matchers.is(true));

        // The resume runs on a virtual thread; wait for the final answer.
        awaitCompletion(session, 30);

        // details=true (default) includes tool cards with the result text,
        // so the answer the model saw is verifiable here.
        String messages = given()
                .get("/api/session/" + session + "/messages")
                .then().statusCode(200)
                .extract().asString();
        assertThat(messages)
                .contains("Selected: Yes")
                .contains("because the design is approved")
                .contains("GATE_ANSWERED_OK");

        // The question is resolved: no pending question remains.
        given()
                .get("/api/session/" + session + "/question")
                .then().statusCode(200)
                .body("id", org.hamcrest.Matchers.emptyString());
    }

    private static void awaitCompletion(String session, int timeoutSeconds) {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            boolean running = Boolean.TRUE.equals(given()
                    .get("/api/session/" + session + "/running")
                    .then().statusCode(200)
                    .extract().path("running"));
            if (!running) {
                // Give the virtual resume thread a moment to journal the
                // final message after the running flag cleared.
                try { Thread.sleep(300); } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                return;
            }
            try { Thread.sleep(300); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new AssertionError("session did not finish within " + timeoutSeconds + "s");
    }

    private static String createSession(String agent) {
        return given()
                .contentType("application/json")
                .body(Map.of("agent", agent))
                .post("/api/session")
                .then().statusCode(200)
                .extract().path("id");
    }

    static void deleteRecursively(Path root) throws Exception {
        if (!Files.exists(root)) return;
        try (var walk = Files.walk(root)) {
            walk.sorted((a, b) -> b.compareTo(a))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
        }
    }

    /**
     * Deterministic OpenAI-compatible SSE provider. First model call emits a
     * {@code question} tool call; once the tool result carrying the selected
     * option is visible, the model concludes the turn.
     */
    static final class FakeLlm {

        private static final java.nio.file.Path LOG =
                java.nio.file.Path.of("/tmp/opencode/qre-fakellm.log");
        private static final java.util.concurrent.atomic.AtomicInteger CALLS =
                new java.util.concurrent.atomic.AtomicInteger();

        static String respond(String body) {
            Result<JsonValue> parsed = Json.parse(body);
            if (!(parsed instanceof Result.Ok<JsonValue> ok)
                    || !(ok.value() instanceof JsonValue.Obj root)) {
                return text("PARSE_ERROR");
            }
            String system = "";
            String toolContent = null;
            boolean hasToolResult = false;
            int messageCount = 0;
            boolean questionToolOffered = false;
            if (root.values().get("tools") instanceof JsonValue.Arr tools) {
                for (JsonValue t : tools.values()) {
                    if (t instanceof JsonValue.Obj o && o.values().get("function") instanceof JsonValue.Obj fn
                            && "question".equals(string(fn, "name"))) {
                        questionToolOffered = true;
                    }
                }
            }
            if (root.values().get("messages") instanceof JsonValue.Arr messages) {
                messageCount = messages.values().size();
                for (JsonValue item : messages.values()) {
                    if (!(item instanceof JsonValue.Obj message)) continue;
                    String role = string(message, "role");
                    if ("system".equals(role)) system = string(message, "content");
                    if ("tool".equals(role)) {
                        hasToolResult = true;
                        toolContent = string(message, "content");
                    }
                }
            }
            int callNo = CALLS.incrementAndGet();
            log("call#%d messages=%d questionToolOffered=%s system=%s hasToolResult=%s".formatted(
                    callNo, messageCount, questionToolOffered,
                    system == null || system.isBlank() ? "<blank>" : system, hasToolResult));
            if (toolContent != null) {
                log("call#%d toolContent=[%s]".formatted(callNo, toolContent));
            };
            if (system == null || system.isBlank()) {
                log("call#%d -> title text".formatted(callNo));
                return text("E2E Title");
            }

            if (hasToolResult && toolContent != null && toolContent.contains("Selected:")) {
                log("call#%d -> final text GATE_ANSWERED_OK".formatted(callNo));
                return text("GATE_ANSWERED_OK");
            }
            // No answer visible yet: (re)issue the question tool call. On the
            // resumed turn the tool returns the stored answer instead of
            // pausing again.
            log("call#%d -> question tool call".formatted(callNo));
            String arguments = "{\"questions\":[{\"header\":\"Gate\",\"question\":\"Proceed?\","
                    + "\"options\":[{\"label\":\"Yes\",\"description\":\"continue\"},"
                    + "{\"label\":\"No\",\"description\":\"stop\"}],\"multiple\":false}]}";
            return toolCall("question", arguments);
        }

        static synchronized void log(String line) {
            try {
                java.nio.file.Files.writeString(LOG, line + "\n",
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            } catch (Exception ignored) {
                // diagnostics only
            }
        }

        private static String toolCall(String name, String arguments) {
            Map<String, JsonValue> call = Map.of(
                    "index", JsonValue.of(0),
                    "id", JsonValue.of("call_1"),
                    "type", JsonValue.of("function"),
                    "function", JsonValue.of(Map.of(
                            "name", JsonValue.of(name),
                            "arguments", JsonValue.of(arguments))));
            String start = frame(Map.of("choices", JsonValue.of(List.of(JsonValue.of(Map.of(
                    "delta", JsonValue.of(Map.of(
                            "tool_calls", JsonValue.of(List.of(JsonValue.of(call)))))))))));
            String finish = frame(Map.of("choices", JsonValue.of(List.of(JsonValue.of(Map.of(
                    "delta", JsonValue.of(Map.of()),
                    "finish_reason", JsonValue.of("tool_calls")))))));
            return start + finish + "data: [DONE]\n\n";
        }

        private static String text(String value) {
            String start = frame(Map.of("choices", JsonValue.of(List.of(JsonValue.of(Map.of(
                    "delta", JsonValue.of(Map.of("content", JsonValue.of(value)))))))));
            String finish = frame(Map.of("choices", JsonValue.of(List.of(JsonValue.of(Map.of(
                    "delta", JsonValue.of(Map.of()),
                    "finish_reason", JsonValue.of("stop")))))));
            return start + finish + "data: [DONE]\n\n";
        }

        private static String frame(Map<String, JsonValue> chunk) {
            return "data: " + Json.encode(JsonValue.of(chunk)) + "\n\n";
        }

        private static String string(JsonValue.Obj object, String key) {
            JsonValue value = object.values().get(key);
            return value instanceof JsonValue.Str str ? str.value() : null;
        }
    }
}
