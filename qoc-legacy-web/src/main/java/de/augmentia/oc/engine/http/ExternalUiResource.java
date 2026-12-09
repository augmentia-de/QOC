package de.augmentia.oc.engine.http;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.config.ConfigProvider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

@jakarta.ws.rs.Path("/app")
@Produces(MediaType.WILDCARD)
public class ExternalUiResource {

    private Path root() {
        String dir = null;
        try {
            dir = ConfigProvider.getConfig().getValue("engine.ui.dir", String.class);
        } catch (Exception ignored) {
        }
        if (dir == null || dir.isBlank()) {
            dir = System.getenv("ENGINE_UI_DIR");
        }
        if (dir == null || dir.isBlank()) return null;
        Path p = Paths.get(dir.trim()).toAbsolutePath().normalize();
        return Files.isDirectory(p) ? p : null;
    }

    @GET
    @jakarta.ws.rs.Path("{path:.*}")
    public Response serve(@PathParam("path") String path) {
        Path root = root();
        if (root == null) return Response.status(Response.Status.NOT_FOUND).build();

        String normalized = path == null ? "" : path;
        if (normalized.startsWith("/")) normalized = normalized.substring(1);

        if (normalized.startsWith("api/") || normalized.startsWith("q/") || normalized.startsWith("core/")) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Path target = root.resolve(normalized).normalize();
        if (!target.startsWith(root)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (normalized.isBlank() || !normalized.contains(".") || Files.isDirectory(target)) {
            Path index = root.resolve("index.html");
            if (Files.isRegularFile(index)) {
                return Response.ok(index.toFile()).type(MediaType.TEXT_HTML_TYPE).build();
            }
        }

        if (!Files.isRegularFile(target)) {
            Path index = root.resolve("index.html");
            if (Files.isRegularFile(index)) {
                return Response.ok(index.toFile()).type(MediaType.TEXT_HTML_TYPE).build();
            }
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        String lower = target.getFileName().toString().toLowerCase(Locale.ROOT);
        MediaType type = mediaType(lower);
        return Response.ok(target.toFile()).type(type).build();
    }

    private static MediaType mediaType(String lower) {
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return MediaType.TEXT_HTML_TYPE;
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return new MediaType("application", "javascript");
        if (lower.endsWith(".css")) return new MediaType("text", "css");
        if (lower.endsWith(".json")) return MediaType.APPLICATION_JSON_TYPE;
        if (lower.endsWith(".svg")) return new MediaType("image", "svg+xml");
        if (lower.endsWith(".png")) return new MediaType("image", "png");
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return new MediaType("image", "jpeg");
        if (lower.endsWith(".gif")) return new MediaType("image", "gif");
        if (lower.endsWith(".ico")) return new MediaType("image", "x-icon");
        if (lower.endsWith(".woff")) return new MediaType("font", "woff");
        if (lower.endsWith(".woff2")) return new MediaType("font", "woff2");
        if (lower.endsWith(".ttf")) return new MediaType("font", "ttf");
        if (lower.endsWith(".map")) return new MediaType("application", "json");
        if (lower.endsWith(".txt")) return MediaType.TEXT_PLAIN_TYPE;
        return MediaType.APPLICATION_OCTET_STREAM_TYPE;
    }
}
