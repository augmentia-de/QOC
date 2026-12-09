package de.augmentia.qoc.host.legacy;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JaxRsSseBridgeTest {

    @Path("/sse")
    public static class SseResource {
        @GET
        public org.reactivestreams.Publisher<String> events() {
            return reactor.core.publisher.Flux.just("{\"a\":1}", "line1\nline2");
        }
    }

    @Test
    void streamsPublisherItemsAsServerSentEvents() throws Exception {
        SseResource resource = new SseResource();
        LegacyHandler handler = new LegacyHandler(resource,
                SseResource.class.getMethod("events"), Map.of(), "text/event-stream");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/sse");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new JaxRsHandlerAdapter(Duration.ofSeconds(5)).handle(request, response, handler);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).startsWith("text/event-stream");
        assertThat(response.getContentAsString())
                .contains("data: {\"a\":1}\n\n")
                .contains("data: line1\ndata: line2\n\n");
    }
}
