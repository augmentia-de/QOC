package de.augmentia.qoc.host.http;

import de.augmentia.oc.engine.http.Engine;
import de.augmentia.oc.engine.http.SessionAccessGuard;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Native port of the Quarkus {@code WorkspaceFileResource}: list, read,
 * download, create, upload and delete workspace files (path-constrained by the
 * engine's workspace policy).
 */
@RestController
@RequestMapping("/api")
public class WorkspaceFileController {

    private static final int MAX_FILE_VIEW_CHARS = 1_000_000;
    private static final int MAX_EDIT_CHARS = 1_000_000;
    private static final Set<String> TEXT_EDIT_EXTENSIONS = Set.of(
            "txt", "md", "json", "yaml", "yml", "xml", "html", "css", "js", "ts",
            "java", "py", "sh", "bash", "properties", "conf", "cfg", "ini", "toml",
            "csv", "log", "sql", "kt", "go", "rs", "c", "cpp", "h", "hpp");

    private final Engine engine;
    private final SessionAccessGuard accessGuard;

    public WorkspaceFileController(Engine engine, SessionAccessGuard accessGuard) {
        this.engine = engine;
        this.accessGuard = accessGuard;
    }

    @GetMapping("/files")
    public ResponseEntity<Map<String, Object>> files(@RequestParam(required = false) String path) {
        try {
            return ResponseEntity.ok(Map.of("data",
                    engine.workspaceFiles().listFiles(path, user(), admin())));
        } catch (RuntimeException e) {
            return badRequest(e.getMessage());
        }
    }

    @GetMapping("/file")
    public ResponseEntity<Map<String, Object>> file(@RequestParam(required = false) String path) {
        try {
            String full = engine.workspaceFiles().readFile(path, user(), admin());
            boolean truncated = full.length() > MAX_FILE_VIEW_CHARS;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("path", path);
            data.put("content", truncated ? full.substring(0, MAX_FILE_VIEW_CHARS) : full);
            data.put("truncated", truncated);
            data.put("totalChars", full.length());
            return ResponseEntity.ok(Map.of("data", data));
        } catch (RuntimeException e) {
            return badRequest(e.getMessage());
        }
    }

    @GetMapping("/file/download")
    public ResponseEntity<Object> downloadFile(@RequestParam(required = false) String path) {
        try {
            byte[] content = engine.workspaceFiles().readFileBytes(path, user(), admin());
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, attachment(path))
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(content);
        } catch (RuntimeException e) {
            return badRequestEntity(e.getMessage());
        }
    }

    @GetMapping("/dir/download")
    public ResponseEntity<Object> downloadDirectory(@RequestParam(required = false) String path) {
        if (!accessGuard.hasRole("admin")) {
            return ResponseEntity.status(403).body(Map.of(
                    "_tag", "Forbidden", "message", "requires role: admin"));
        }
        try {
            byte[] zip = engine.workspaceFiles().zipDirectory(path, user(), admin());
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + fileName(path) + ".zip\"")
                    .contentType(MediaType.parseMediaType("application/zip"))
                    .body(zip);
        } catch (RuntimeException e) {
            return badRequestEntity(e.getMessage());
        }
    }

    @PostMapping("/file")
    public ResponseEntity<Map<String, Object>> createFile(@RequestBody(required = false) Map<String, String> body) {
        if (body == null || body.get("path") == null || body.get("path").isBlank()) {
            return badRequest("path must not be blank");
        }
        String path = body.get("path");
        String content = body.get("content") == null ? "" : body.get("content");
        if (content.length() > MAX_EDIT_CHARS) {
            return ResponseEntity.status(413).body(Map.of(
                    "_tag", "TooLarge", "message", "content exceeds " + MAX_EDIT_CHARS + " characters"));
        }
        String lower = path.toLowerCase();
        int dot = lower.lastIndexOf('.');
        String extension = dot >= 0 ? lower.substring(dot + 1) : "";
        if (!extension.isBlank() && !TEXT_EDIT_EXTENSIONS.contains(extension)) {
            return badRequest("file type not editable: " + extension);
        }
        try {
            engine.workspaceFiles().createFile(path, content, user(), admin());
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    @PostMapping(value = "/file/upload", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<Map<String, Object>> uploadFile(@RequestParam(required = false) String path,
            @RequestBody(required = false) byte[] body) {
        ResponseEntity<Map<String, Object>> denied = requireAdmin();
        if (denied != null) return denied;
        if (path == null || path.isBlank()) {
            return badRequest("path must not be blank");
        }
        try {
            engine.workspaceFiles().writeFile(path, body == null ? new byte[0] : body);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (IllegalArgumentException e) {
            return badRequest(e.getMessage());
        }
    }

    @DeleteMapping("/file")
    public ResponseEntity<Map<String, Object>> deleteFile(@RequestParam(required = false) String path) {
        try {
            engine.workspaceFiles().deletePath(path, user(), admin());
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (RuntimeException e) {
            return badRequest(e.getMessage());
        }
    }

    private String user() {
        return accessGuard.currentUser();
    }

    private boolean admin() {
        return accessGuard.isAdmin();
    }

    private ResponseEntity<Map<String, Object>> requireAdmin() {
        if (accessGuard.hasRole("admin")) return null;
        return ResponseEntity.status(403).body(Map.of(
                "_tag", "Forbidden", "message", "requires role: admin"));
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest", "message", message == null ? "bad request" : message));
    }

    private static ResponseEntity<Object> badRequestEntity(String message) {
        return ResponseEntity.badRequest().body(Map.of(
                "_tag", "BadRequest", "message", message == null ? "bad request" : message));
    }

    private static String attachment(String path) {
        String name = path == null ? "file" : path.substring(path.lastIndexOf('/') + 1);
        if (name.isBlank()) name = "file";
        return "attachment; filename=\"" + name + "\"";
    }

    private static String fileName(String path) {
        if (path == null || path.isBlank()) return "workspace";
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.isBlank() ? "workspace" : name;
    }
}
