package de.augmentia.qoc.cli.config;

import de.augmentia.qoc.cli.client.QocClient;
import de.augmentia.qoc.cli.output.ColorMode;
import de.augmentia.qoc.cli.output.EventRenderer;
import de.augmentia.qoc.cli.output.OutputFormat;
import de.augmentia.qoc.cli.output.RenderOptions;
import picocli.CommandLine.Option;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/** Global and per-command options, including config/env precedence. */
public class GlobalOptions {

    private static final CliConfig CONFIG = CliConfig.load();

    private static String rootUrl;
    private static String rootToken;
    private static Integer rootTimeoutSeconds;
    private static boolean rootJson;
    private static String rootFormat;
    private static String rootColor;
    private static boolean rootNoColor;
    private static boolean rootThinking;
    private static boolean rootToolInput;
    private static boolean rootVerbose;
    private static boolean rootQuiet;
    private static boolean rootFull;
    private static Integer rootMaxToolOutput;

    @Option(names = {"-u", "--url"}, description = "QOC server base URL")
    public String url;

    @Option(names = {"-t", "--token"}, description = "Bearer token")
    public String token;

    @Option(names = {"--timeout"}, description = "HTTP timeout in seconds")
    public Integer timeoutSeconds;

    @Option(names = {"--json"}, description = "Shortcut for --format json")
    public boolean json;

    @Option(names = {"--format"}, description = "Output format: auto|text|pretty|plain|json|jsonl|markdown")
    public String format;

    @Option(names = {"--thinking"}, description = "Show model reasoning events")
    public boolean thinking;

    @Option(names = {"--tool-input"}, description = "Show tool arguments")
    public boolean toolInput;

    @Option(names = {"--verbose"}, description = "Show all diagnostic events")
    public boolean verbose;

    @Option(names = {"--quiet"}, description = "Print only the final result")
    public boolean quiet;

    @Option(names = {"--color"}, description = "Color: auto|always|never")
    public String color;

    @Option(names = {"--no-color"}, description = "Disable ANSI colors")
    public boolean noColor;

    @Option(names = {"--max-tool-output"}, description = "Maximum tool result characters")
    public Integer maxToolOutput;

    @Option(names = {"--full"}, description = "Do not truncate tool results")
    public boolean full;

    public static void setRootUrl(String value) { rootUrl = value; }
    public static void setRootToken(String value) { rootToken = value; }
    public static void setRootTimeoutSeconds(int value) { rootTimeoutSeconds = value; }
    public static void setRootJson(boolean value) { rootJson = value; }
    public static void setRootFormat(String value) { rootFormat = value; }
    public static void setRootColor(String value) { rootColor = value; }
    public static void setRootNoColor(boolean value) { rootNoColor = value; }
    public static void setRootThinking(boolean value) { rootThinking = value; }
    public static void setRootToolInput(boolean value) { rootToolInput = value; }
    public static void setRootVerbose(boolean value) { rootVerbose = value; }
    public static void setRootQuiet(boolean value) { rootQuiet = value; }
    public static void setRootFull(boolean value) { rootFull = value; }
    public static void setRootMaxToolOutput(Integer value) { rootMaxToolOutput = value; }

    public String resolvedUrl() {
        if (url != null && !url.isBlank()) return url.trim();
        if (rootUrl != null && !rootUrl.isBlank()) return rootUrl.trim();
        String env = env("QOC_URL");
        if (env != null) return env;
        String config = CONFIG.url();
        if (config != null) return config;
        return "http://localhost:8080";
    }

    public String resolvedToken() {
        if (token != null && !token.isBlank()) return token.trim();
        if (rootToken != null && !rootToken.isBlank()) return rootToken.trim();
        String env = env("QOC_TOKEN");
        if (env != null) return env;
        return CONFIG.token();
    }

    public int resolvedTimeoutSeconds() {
        if (timeoutSeconds != null && timeoutSeconds > 0) return timeoutSeconds;
        if (rootTimeoutSeconds != null && rootTimeoutSeconds > 0) return rootTimeoutSeconds;
        Integer env = integerEnv("QOC_TIMEOUT");
        if (env != null && env > 0) return env;
        Integer config = CONFIG.timeout();
        if (config != null && config > 0) return config;
        return 60;
    }

    public OutputFormat resolvedFormat() {
        if (format != null && !format.isBlank()) return OutputFormat.parse(format);
        if (rootFormat != null && !rootFormat.isBlank()) return OutputFormat.parse(rootFormat);
        if (json || rootJson) return OutputFormat.JSON;
        String env = env("QOC_FORMAT");
        if (env != null) return OutputFormat.parse(env);
        String config = CONFIG.format();
        if (config != null) return OutputFormat.parse(config);
        return OutputFormat.AUTO;
    }

    public ColorMode resolvedColorMode() {
        if (noColor || rootNoColor) return ColorMode.NEVER;
        if (color != null && !color.isBlank()) return ColorMode.parse(color);
        if (rootColor != null && !rootColor.isBlank()) return ColorMode.parse(rootColor);
        String env = env("QOC_COLOR");
        if (env != null) return ColorMode.parse(env);
        String config = CONFIG.color();
        if (config != null) return ColorMode.parse(config);
        return ColorMode.AUTO;
    }

    public boolean resolvedThinking() {
        return thinking || rootThinking || boolEnv("QOC_THINKING") || CONFIG.thinking();
    }

    public boolean resolvedToolInput() {
        return toolInput || rootToolInput || boolEnv("QOC_TOOL_INPUT") || CONFIG.toolInput();
    }

    public boolean resolvedVerbose() {
        return verbose || rootVerbose || boolEnv("QOC_VERBOSE") || CONFIG.verbose();
    }

    public boolean resolvedQuiet() {
        return quiet || rootQuiet || boolEnv("QOC_QUIET") || CONFIG.quiet();
    }

    public boolean resolvedFull() {
        return full || rootFull || boolEnv("QOC_FULL") || CONFIG.full();
    }

    public int resolvedMaxToolOutput() {
        if (maxToolOutput != null && maxToolOutput >= 0) return maxToolOutput;
        if (rootMaxToolOutput != null && rootMaxToolOutput >= 0) return rootMaxToolOutput;
        Integer env = integerEnv("QOC_MAX_TOOL_OUTPUT");
        if (env != null && env >= 0) return env;
        Integer config = CONFIG.maxToolOutput();
        if (config != null && config >= 0) return config;
        return 300;
    }

    public boolean isJson() {
        return resolvedFormat() == OutputFormat.JSON;
    }

    public boolean isStructured() {
        return resolvedFormat().isStructured();
    }

    public RenderOptions renderOptions() {
        OutputFormat selected = resolvedFormat();
        boolean tty = System.console() != null;
        if (selected == OutputFormat.AUTO) {
            selected = tty ? OutputFormat.PRETTY : OutputFormat.PLAIN;
        }
        boolean color = selected == OutputFormat.PRETTY
                && resolvedColorMode().enabledFor(tty);
        return new RenderOptions(selected, resolvedThinking(), resolvedToolInput(),
                resolvedVerbose(), resolvedQuiet(), resolvedMaxToolOutput(),
                resolvedFull(), color);
    }

    public EventRenderer renderer() {
        return new EventRenderer(System.out, System.err, renderOptions());
    }

    public QocClient client() {
        return new QocClient(resolvedUrl(), resolvedToken(),
                Duration.ofSeconds(resolvedTimeoutSeconds()));
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static boolean boolEnv(String name) {
        String value = env(name);
        return value != null && Boolean.parseBoolean(value);
    }

    private static Integer integerEnv(String name) {
        String value = env(name);
        if (value == null) return null;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String defaultSessionId() {
        try {
            Path p = Path.of(System.getProperty("user.home"), ".qoc", "session");
            if (Files.exists(p)) return Files.readString(p).trim();
        } catch (IOException ignored) {
        }
        return null;
    }

    public static void saveSessionId(String id) {
        try {
            Path dir = Path.of(System.getProperty("user.home"), ".qoc");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("session"), id);
        } catch (IOException ignored) {
        }
    }
}
