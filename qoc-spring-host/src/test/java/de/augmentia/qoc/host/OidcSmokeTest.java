package de.augmentia.qoc.host;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static io.restassured.RestAssured.given;

/**
 * Ported from the Quarkus host: OIDC smoke test. Skipped without an
 * {@code OIDC_ISSUER}; the issuer maps to {@code qoc.security.oidc.issuer-uri}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OidcSmokeTest extends SpringHttpTestSupport {

    @Test
    void withoutTokenIsRejected() {
        Assumptions.assumeTrue(System.getenv("OIDC_ISSUER") != null, "OIDC_ISSUER not set");
        given().get("/api/config")
                .then().statusCode(401);
    }

    @Test
    void withTokenIsAccepted() {
        String token = System.getenv("OIDC_TEST_TOKEN");
        Assumptions.assumeTrue(token != null && !token.isBlank(), "OIDC_TEST_TOKEN not set");
        given().header("Authorization", "Bearer " + token)
                .get("/api/config")
                .then().statusCode(200);
    }
}
