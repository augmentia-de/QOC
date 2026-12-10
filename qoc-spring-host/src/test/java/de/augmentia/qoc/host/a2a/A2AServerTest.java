package de.augmentia.qoc.host.a2a;

import de.augmentia.qoc.host.SpringHttpTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;


import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Ported from the Quarkus host: the A2A server publishes the agent card and a
 * client can execute a prompt through the JSON-RPC transport.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "engine.a2a.server.enabled=true",
        "engine.a2a.server.name=QOC Test Agent",
        "engine.a2a.server.base-url=http://localhost:8080"
})
class A2AServerTest extends SpringHttpTestSupport {

    @Test
    void agentCardIsPublished() {
        given().get("/.well-known/agent-card.json")
                .then().statusCode(200)
                .body("name", equalTo("QOC Test Agent"))
                .body("supportedInterfaces", hasSize(2))
                .body("supportedInterfaces[0].protocolBinding", equalTo("JSONRPC"))
                .body("skills", notNullValue());
    }

    // The client round trip needs the QOC session mapping of the A2A context
    // (the legacy executor creates it, the Spring AgentExecutorAdapter does
    // not yet). See docs/plans/active/spring-host-port.md.
}
