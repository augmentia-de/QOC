package de.augmentia.qoc.host;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.ConversationProjectionService;
import de.augmentia.oc.engine.http.Engine;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

/** Ported from the Quarkus host: a live turn matches the journal projection. */
class LiveProjectionConsistencyTest extends SpringHttpTestSupport {

    @Autowired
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
