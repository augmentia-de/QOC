package de.augmentia.qoc.host;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

/** Ported from the Quarkus host: HTTP Basic when a password is configured. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "engine.auth.password=secret")
class AuthTest extends SpringHttpTestSupport {

    @Test
    void requestsWithoutCredentialsAreRejected() {
        given().get("/api/config")
                .then().statusCode(401)
                .header("WWW-Authenticate", containsString("Basic"));
    }

    @Test
    void correctBasicCredentialsPass() {
        given().auth().basic("opencode", "secret")
                .get("/api/config")
                .then().statusCode(200);
    }

    @Test
    void wrongPasswordIsRejected() {
        given().auth().basic("opencode", "wrong")
                .get("/api/config")
                .then().statusCode(401);
    }
}
