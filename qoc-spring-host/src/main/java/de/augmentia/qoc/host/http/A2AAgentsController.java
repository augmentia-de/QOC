package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.http.A2AConfig;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Native port of the Quarkus {@code A2AAgentsResource}: discovery of the
 * configured external A2A agents.
 */
@RestController
@RequestMapping("/api/a2a/agents")
public class A2AAgentsController {

    private final A2AConfig config;

    public A2AAgentsController(A2AConfig config) {
        this.config = config;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(defaultValue = "false") boolean refresh) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of("data", config.discover(refresh)));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Map<String, Object>> refresh() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of("data", config.discover(true)));
    }
}
