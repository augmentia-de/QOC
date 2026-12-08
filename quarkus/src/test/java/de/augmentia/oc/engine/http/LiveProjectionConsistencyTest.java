package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.SessionId;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
class LiveProjectionConsistencyTest {

    @Inject
    Engine engine;

    @Test
    void liveTurnMatchesTheJournalProjection() {
        String id = given()
                .contentType(ContentType.JSON)
                .post("/api/session")
                .then().statusCode(200)
                .extract().path("id");
        try {
            given()
                    .contentType(ContentType.JSON)
                    .body(Map.of("text", "projection check"))
                    .post("/api/session/" + id + "/prompt")
                    .then().statusCode(200);

            ConversationProjectionService.Verification verification =
                    engine.verifyConversationProjection(SessionId.parse(id));
            assertThat(verification.consistent())
                    .as("differences: %s", verification.differences())
                    .isTrue();
        } finally {
            given().delete("/api/session/" + id);
        }
    }
}
