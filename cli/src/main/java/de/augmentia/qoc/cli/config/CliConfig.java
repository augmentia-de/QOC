package de.augmentia.qoc.cli.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Optional CLI configuration from {@code ~/.config/qoc/cli.json} (or
 * {@code $XDG_CONFIG_HOME/qoc/cli.json}).
 *
 * <p>Precedence is flags > environment > this file > defaults. A missing or
 * malformed file is ignored; the CLI remains usable without configuration.</p>
 */
public final class CliConfig {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final CliConfig EMPTY = new CliConfig(null);

    private final JsonNode root;

    private CliConfig(JsonNode root) {
        this.root = root;
    }

    public static CliConfig load() {
        Path path = path();
        if (path == null || !Files.isRegularFile(path)) return EMPTY;
        try {
            return new CliConfig(MAPPER.readTree(Files.readString(path)));
        } catch (Exception e) {
            return EMPTY;
        }
    }

    private static Path path() {
        String xdg = System.getenv("XDG_CONFIG_HOME");
        if (xdg != null && !xdg.isBlank()) {
            return Path.of(xdg).resolve("qoc").resolve("cli.json");
        }
        String home = System.getProperty("user.home");
        if (home == null || home.isBlank()) return null;
        return Path.of(home).resolve(".config").resolve("qoc").resolve("cli.json");
    }

    public String url() { return text("url"); }
    public String token() { return text("token"); }
    public String format() { return text("format"); }
    public String color() { return text("color"); }

    public Integer timeout() {
        JsonNode value = field("timeout");
        return value != null && value.isInt() ? value.asInt() : null;
    }

    public boolean thinking() { return bool("thinking"); }
    public boolean toolInput() { return bool("toolInput"); }
    public boolean verbose() { return bool("verbose"); }
    public boolean quiet() { return bool("quiet"); }
    public boolean full() { return bool("full"); }

    public Integer maxToolOutput() {
        JsonNode value = field("maxToolOutput");
        return value != null && value.isInt() ? value.asInt() : null;
    }

    private JsonNode field(String name) {
        return root == null ? null : root.get(name);
    }

    private String text(String name) {
        JsonNode value = field(name);
        return value != null && value.isTextual() && !value.asText().isBlank()
                ? value.asText().trim() : null;
    }

    private boolean bool(String name) {
        JsonNode value = field(name);
        if (value == null) return false;
        if (value.isBoolean()) return value.asBoolean();
        return "true".equalsIgnoreCase(value.asText(""));
    }
}
