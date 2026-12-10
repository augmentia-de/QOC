package de.augmentia.qoc.host;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ported from the Quarkus host: e-mail tool E2E. Needs a live provider key and
 * mail server; skipped otherwise. Credentials come only from the environment.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.provider.scripted=false",
        "engine.workspace=${java.io.tmpdir}/qoc-email-e2e",
        "engine.instructions.enabled=false"
})
class EmailE2ETest extends SpringHttpTestSupport {

    @DynamicPropertySource
    static void email(DynamicPropertyRegistry registry) {
        registry.add("engine.email.imap-host", () -> env("ENGINE_EMAIL_IMAP_HOST", ""));
        registry.add("engine.email.imap-port", () -> env("ENGINE_EMAIL_IMAP_PORT", "143"));
        registry.add("engine.email.imap-ssl", () -> env("ENGINE_EMAIL_IMAP_SSL", "false"));
        registry.add("engine.email.imap-user", () -> env("ENGINE_EMAIL_IMAP_USER", ""));
        registry.add("engine.email.imap-password", () -> env("ENGINE_EMAIL_IMAP_PASSWORD", ""));
        registry.add("engine.email.smtp-host", () -> env("ENGINE_EMAIL_SMTP_HOST", ""));
        registry.add("engine.email.smtp-port", () -> env("ENGINE_EMAIL_SMTP_PORT", "587"));
        registry.add("engine.email.smtp-starttls", () -> env("ENGINE_EMAIL_SMTP_STARTTLS", "true"));
        registry.add("engine.email.smtp-user", () -> env("ENGINE_EMAIL_SMTP_USER", ""));
        registry.add("engine.email.smtp-password", () -> env("ENGINE_EMAIL_SMTP_PASSWORD", ""));
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static boolean available() {
        String key = System.getenv("OPENAI_API_KEY");
        return key != null && !key.isBlank();
    }

    @Test
    void fetchListsInbox() {
        Assumptions.assumeTrue(available());
        String id = createSession("build");
        String text = prompt(id, "Call the tool email_fetch with arguments {\\\"folder\\\": \\\"INBOX\\\", \\\"limit\\\": 3}. Then summarize the result in one sentence.");
        assertThat(text).isNotBlank();
        System.out.println("FETCH RESULT: " + text);
    }

    @Test
    void readFirstMessage() {
        Assumptions.assumeTrue(available());
        String id = createSession("build");
        String text = prompt(id, "Call email_fetch with {\\\"folder\\\": \\\"INBOX\\\", \\\"limit\\\": 1}. Then call email_read with the uid from the result. Report the subject.");
        assertThat(text).isNotBlank();
        System.out.println("READ RESULT: " + text);
    }

    @Test
    void sendEmail() {
        Assumptions.assumeTrue(available());
        String id = createSession("build");
        String subject = "QOC E2E test " + System.currentTimeMillis();
        String text = prompt(id, "Use email_send to send an email to " + env("ENGINE_EMAIL_TO", "")
                + " with subject '" + subject + "' and body 'Hello from QOC E2E test'. Confirm success.");
        assertThat(text).isNotBlank();
        System.out.println("SEND RESULT: " + text);
    }

    private static String createSession(String agent) {
        return given()
                .contentType("application/json")
                .body(Map.of("agent", agent))
                .post("/api/session")
                .then().statusCode(200)
                .extract().path("id");
    }

    private static String prompt(String sessionId, String text) {
        return given()
                .contentType("application/json")
                .body(Map.of("text", text))
                .post("/api/session/" + sessionId + "/prompt")
                .then().statusCode(200)
                .extract().path("text");
    }
}
