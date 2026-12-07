package de.augmentia.qoc.workflowrunner.factory.gate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Minimal ProcessBuilder-based command runner for the gate nodes.
 *
 * <p>Accepts a single command string (run through the platform shell, so
 * {@code mvn test}, {@code sh -c "..."} etc. work) and captures stdout/stderr
 * with a configurable timeout. Intentionally has no Maven-specific logic so the
 * gates can run any external checker.</p>
 */
public final class ProcessRunner {

    private ProcessRunner() {}

    public record Result(int exitCode, String output, boolean timedOut, long durationMs) {
        public boolean success() { return !timedOut && exitCode == 0; }
    }

    public static Result run(Path workDir, String command, int timeoutSeconds) {
        if (command == null || command.isBlank()) {
            return new Result(-1, "no command configured", false, 0L);
        }
        String rejection = CommandPolicy.rejection(command);
        if (rejection != null) {
            return new Result(-1, rejection, false, 0L);
        }
        if (timeoutSeconds <= 0) timeoutSeconds = 300;
        List<String> parts;
        if (System.getProperty("os.name", "").toLowerCase().contains("windows")) {
            parts = List.of("cmd.exe", "/c", command);
        } else {
            parts = List.of("sh", "-c", command);
        }
        long started = System.currentTimeMillis();
        try {
            ProcessBuilder pb = new ProcessBuilder(parts).directory(workDir.toFile())
                    .redirectErrorStream(true);
            Process p = pb.start();
            java.util.concurrent.atomic.AtomicReference<byte[]> outRef =
                    new java.util.concurrent.atomic.AtomicReference<>(new byte[0]);
            Thread reader = new Thread(() -> {
                try (java.io.InputStream is = p.getInputStream()) {
                    outRef.set(is.readAllBytes());
                } catch (Exception e) {
                    outRef.set(("failed to read output: " + e.getMessage()).getBytes(StandardCharsets.UTF_8));
                }
            });
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            long duration = System.currentTimeMillis() - started;
            if (!finished) {
                p.destroyForcibly();
                try { reader.join(1000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                return new Result(-1, new String(outRef.get(), StandardCharsets.UTF_8)
                        + "\n[timeout after " + timeoutSeconds + "s]", true, duration);
            }
            reader.join();
            return new Result(p.exitValue(), new String(outRef.get(), StandardCharsets.UTF_8), false, duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - started;
            return new Result(-1, "failed to execute: " + e.getMessage(), false, duration);
        }
    }

    public static Result run(Path workDir, List<String> command, int timeoutSeconds) {
        if (command == null || command.isEmpty()) {
            return new Result(-1, "no command configured", false, 0L);
        }
        String rejection = CommandPolicy.rejection(command);
        if (rejection != null) {
            return new Result(-1, rejection, false, 0L);
        }
        if (timeoutSeconds <= 0) timeoutSeconds = 300;
        long started = System.currentTimeMillis();
        try {
            ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(command)).directory(workDir.toFile())
                    .redirectErrorStream(true);
            Process p = pb.start();
            java.util.concurrent.atomic.AtomicReference<byte[]> outRef =
                    new java.util.concurrent.atomic.AtomicReference<>(new byte[0]);
            Thread reader = new Thread(() -> {
                try (java.io.InputStream is = p.getInputStream()) {
                    outRef.set(is.readAllBytes());
                } catch (Exception e) {
                    outRef.set(("failed to read output: " + e.getMessage()).getBytes(StandardCharsets.UTF_8));
                }
            });
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            long duration = System.currentTimeMillis() - started;
            if (!finished) {
                p.destroyForcibly();
                try { reader.join(1000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                return new Result(-1, new String(outRef.get(), StandardCharsets.UTF_8)
                        + "\n[timeout after " + timeoutSeconds + "s]", true, duration);
            }
            reader.join();
            return new Result(p.exitValue(), new String(outRef.get(), StandardCharsets.UTF_8), false, duration);
        } catch (Exception e) {
            long duration = System.currentTimeMillis() - started;
            return new Result(-1, "failed to execute: " + e.getMessage(), false, duration);
        }
    }
}