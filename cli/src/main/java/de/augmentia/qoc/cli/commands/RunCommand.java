package de.augmentia.qoc.cli.commands;

import com.fasterxml.jackson.databind.JsonNode;
import de.augmentia.qoc.cli.client.QocClient;
import de.augmentia.qoc.cli.config.GlobalOptions;
import de.augmentia.qoc.cli.output.EventRenderer;
import de.augmentia.qoc.cli.output.OutputFormat;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.util.Map;

@Command(mixinStandardHelpOptions = true, name = "run", description = "Run a single prompt (one-shot).")
public class RunCommand implements Runnable {
    @Mixin
    GlobalOptions opts;

    @Option(names = {"-a", "--agent"}, defaultValue = "build") String agent;
    @Option(names = {"-s", "--session"}) String session;
    @Parameters(index = "0", arity = "1..*", description = "Prompt text") String[] prompt;

    @Override
    public void run() {
        String text = String.join(" ", prompt);
        EventRenderer renderer = opts.renderer();
        try {
            String sid = session;
            if (sid == null || sid.isBlank()) {
                JsonNode s = opts.client().post("/api/session", Map.of("agent", agent));
                sid = s.path("id").asText();
                GlobalOptions.saveSessionId(sid);
            }

            if (renderer.format() == OutputFormat.JSON || opts.resolvedQuiet()) {
                JsonNode r = opts.client().post("/api/session/" + sid + "/prompt",
                        Map.of("text", text));
                renderer.finish(r, sid);
                return;
            }

            QocClient.EventStream stream = null;
            try {
                stream = opts.client().streamEvents(sid, renderer::onEvent);
            } catch (Exception e) {
                System.err.println("[sse] " + e.getMessage());
            }
            try {
                JsonNode r = opts.client().post("/api/session/" + sid + "/prompt",
                        Map.of("text", text));
                if (stream != null) {
                    Thread.sleep(150);
                }
                renderer.finish(r, sid);
            } finally {
                if (stream != null) stream.close();
            }
        } catch (Exception e) {
            System.err.println("run failed: " + e.getMessage());
            System.exit(1);
        }
    }
}
