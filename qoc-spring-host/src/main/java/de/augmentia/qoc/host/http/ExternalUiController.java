package de.augmentia.qoc.host.http;

import de.augmentia.qoc.host.config.QocProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Port of the Quarkus {@code ExternalUiResource}: serves the external UI from
 * {@code qoc.ui.dir} (or {@code ENGINE_UI_DIR}) under {@code /app/**}, with an
 * SPA fallback to {@code index.html}.
 */
@RestController
public class ExternalUiController {

    private final QocProperties properties;

    public ExternalUiController(QocProperties properties) {
        this.properties = properties;
    }

    @GetMapping({"/app", "/app/**"})
    public ResponseEntity<Resource> serve(HttpServletRequest request) {
        Path root = root();
        if (root == null) return ResponseEntity.notFound().build();

        String path = request.getRequestURI();
        int appIndex = path.indexOf("/app");
        String normalized = appIndex >= 0 ? path.substring(appIndex + "/app".length()) : "";
        if (normalized.startsWith("/")) normalized = normalized.substring(1);

        if (normalized.startsWith("api/") || normalized.startsWith("q/") || normalized.startsWith("core/")) {
            return ResponseEntity.notFound().build();
        }

        Path target = root.resolve(normalized).normalize();
        if (!target.startsWith(root)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        if (normalized.isBlank() || !normalized.contains(".") || Files.isDirectory(target)) {
            ResponseEntity<Resource> indexResponse = index(root);
            if (indexResponse != null) return indexResponse;
        }
        if (!Files.isRegularFile(target)) {
            ResponseEntity<Resource> indexResponse = index(root);
            return indexResponse != null ? indexResponse : ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(mediaType(target.getFileName().toString().toLowerCase(Locale.ROOT)))
                .body(new FileSystemResource(target));
    }

    private Path root() {
        Path dir = properties.ui() == null ? null : properties.ui().dir();
        if (dir == null) {
            String env = System.getenv("ENGINE_UI_DIR");
            if (env != null && !env.isBlank()) dir = Path.of(env.trim());
        }
        if (dir == null) return null;
        Path normalized = dir.toAbsolutePath().normalize();
        return Files.isDirectory(normalized) ? normalized : null;
    }

    private static ResponseEntity<Resource> index(Path root) {
        Path index = root.resolve("index.html");
        if (!Files.isRegularFile(index)) return null;
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(new FileSystemResource(index));
    }

    private static MediaType mediaType(String lower) {
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return MediaType.TEXT_HTML;
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return MediaType.parseMediaType("application/javascript");
        if (lower.endsWith(".css")) return MediaType.parseMediaType("text/css");
        if (lower.endsWith(".json")) return MediaType.APPLICATION_JSON;
        if (lower.endsWith(".svg")) return MediaType.parseMediaType("image/svg+xml");
        if (lower.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return MediaType.IMAGE_JPEG;
        if (lower.endsWith(".gif")) return MediaType.IMAGE_GIF;
        if (lower.endsWith(".ico")) return MediaType.parseMediaType("image/x-icon");
        if (lower.endsWith(".woff")) return MediaType.parseMediaType("font/woff");
        if (lower.endsWith(".woff2")) return MediaType.parseMediaType("font/woff2");
        if (lower.endsWith(".ttf")) return MediaType.parseMediaType("font/ttf");
        if (lower.endsWith(".map")) return MediaType.APPLICATION_JSON;
        if (lower.endsWith(".txt")) return MediaType.TEXT_PLAIN;
        return MediaType.APPLICATION_OCTET_STREAM;
    }
}
