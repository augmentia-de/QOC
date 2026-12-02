package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Scheduled trigger node — starts workflow execution at a specified time.
 *
 * <p>Supports cron-like expressions and simple intervals:</p>
 * <ul>
 *   <li>{@code cron}: "0 0 9 * * MON-FRI" (daily at 9:00 on weekdays)</li>
 *   <li>{@code interval_seconds}: 300 (every 5 minutes)</li>
 *   <li>{@code at}: "2026-12-01T09:00:00" (one-time at specific datetime)</li>
 *   <li>{@code delay_seconds}: 60 (wait 60 seconds then proceed)</li>
 * </ul>
 *
 * <p>When the schedule is not yet due, returns {@code WAITING} and the
 * workflow pauses. When due, returns {@code TRIGGERED} and proceeds.</p>
 */
public final class ScheduledTriggerNode implements NodeHandler {

    /** Injection seam so tests do not have to sleep in real time. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final Sleeper sleeper;

    public ScheduledTriggerNode() {
        this(Thread::sleep);
    }

    ScheduledTriggerNode(Sleeper sleeper) {
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
    }

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        Map<String, Object> structured = new LinkedHashMap<>();

        // Mutable schedule variables (defaults from opts)
        String cron = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "cron", "schedule"), "");
        String at = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "at", "datetime", "trigger_at"), "");
        int intervalSeconds = Math.max(0, Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "interval_seconds", "interval"), "0")));
        int delaySeconds = Math.max(0, Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "delay_seconds", "delay"), "0")));
        // timezone (optional; defaults to system default)
        String tzOpt = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "timezone", "tz", "zone"), "");
        ZoneId zone;
        try {
            zone = tzOpt.isBlank() ? ZoneId.systemDefault() : ZoneId.of(tzOpt);
        } catch (Exception e) {
            zone = ZoneId.systemDefault();
            structured.put("timezone_error", e.getMessage());
        }
        boolean recurring = Boolean.parseBoolean(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "recurring"), "false"));

        // Support input as text or file path
        String inputText = input;
        String inputPath = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "input_path", "inputPath", "file", "file_path", "filePath"), "");
        if (!inputPath.isBlank()) {
            try {
                inputText = java.nio.file.Files.readString(java.nio.file.Path.of(inputPath));
                structured.put("input_source", "file");
                structured.put("input_path", inputPath);
            } catch (Exception e) {
                structured.put("input_source", "file_error");
                structured.put("input_error", e.getMessage());
                inputText = input;
            }
        } else {
            structured.put("input_source", "text");
        }

        // Parse schedule from input text if present (JSON or direct cron)
        if (inputText != null && !inputText.isBlank()) {
            try {
                Object parsed = NodeDispatchHelper.tryParseJson(inputText);
                if (parsed instanceof Map<?, ?> m) {
                    if (m.containsKey("cron")) cron = String.valueOf(m.get("cron"));
                    if (m.containsKey("at")) at = String.valueOf(m.get("at"));
                    if (m.containsKey("interval_seconds")) intervalSeconds = ((Number) m.get("interval_seconds")).intValue();
                    if (m.containsKey("delay_seconds")) delaySeconds = ((Number) m.get("delay_seconds")).intValue();
                    if (m.containsKey("recurring")) recurring = Boolean.parseBoolean(String.valueOf(m.get("recurring")));
                }
            } catch (Exception ignored) {
                if (inputText.trim().matches("\\d+[\\s\\*/,-]+.*")) {
                    cron = inputText.trim();
                }
            }
        }

        // Override with opts (opts take precedence over input)
        cron = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "cron", "schedule"), cron);
        at = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "at", "datetime", "trigger_at"), at);
        intervalSeconds = Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "interval_seconds", "interval"), String.valueOf(intervalSeconds)));
        delaySeconds = Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "delay_seconds", "delay"), String.valueOf(delaySeconds)));
        recurring = Boolean.parseBoolean(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "recurring"), String.valueOf(recurring)));

        ZonedDateTime now = ZonedDateTime.now(zone);
        structured.put("current_time", now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        structured.put("timezone", zone.getId());

        boolean triggered = false;
        String triggerReason = "";

        if (!at.isBlank()) {
            // One-time trigger at specific datetime
            ZonedDateTime triggerTime;
            try {
                triggerTime = ZonedDateTime.parse(at);
            } catch (Exception e) {
                try {
                    triggerTime = LocalDateTime.parse(at).atZone(zone);
                } catch (Exception e2) {
                    structured.put("at_error", e2.getMessage());
                    triggerTime = null;
                }
            }
            if (triggerTime == null) {
                triggered = false;
                triggerReason = "Invalid 'at' datetime: " + at;
            } else if (now.isAfter(triggerTime) || now.isEqual(triggerTime)) {
                triggered = true;
                triggerReason = "Scheduled time reached: " + at;
            } else {
                long waitSeconds = Duration.between(now, triggerTime).getSeconds();
                structured.put("wait_seconds", waitSeconds);
                structured.put("trigger_at", at);
                triggerReason = "Waiting until " + at;
            }
        } else if (delaySeconds > 0) {
            // A delay is meant to keep this node (and therefore the workflow)
            // on the current step until the time has actually elapsed. The
            // previous state-machine version returned WAITING immediately, but
            // WorkflowStepProviderImpl treats a COMPLETED node as success and
            // advances to the next edge, so the configured delay was skipped.
            long until = now.toEpochSecond() + delaySeconds;
            Object untilObj = ctx.getState("scheduled_trigger_until");
            if (untilObj instanceof Number n && n.longValue() > now.toEpochSecond()) {
                // Re-entry (resume/retry): only wait the remaining time.
                until = n.longValue();
            }
            ctx.setState("scheduled_trigger_until", until);

            long waitSeconds = Math.max(0, until - now.toEpochSecond());
            if (waitSeconds > 0) {
                structured.put("wait_seconds", waitSeconds);
                sleepSeconds(waitSeconds);
                now = ZonedDateTime.now(zone);
                structured.put("current_time", now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
                structured.put("waited_seconds", waitSeconds);
            }
            triggered = true;
            triggerReason = "Delay completed after " + delaySeconds + " seconds";

            if (recurring) {
                ctx.setState("scheduled_trigger_until", now.toEpochSecond() + delaySeconds);
            } else {
                ctx.setState("scheduled_trigger_last", 0L);
                ctx.setState("scheduled_trigger_until", 0L);
            }
        } else if (intervalSeconds > 0) {
            // Recurring interval
            long lastTrigger = 0;
            Object lastTriggerObj = ctx.getState("scheduled_trigger_last");
            if (lastTriggerObj instanceof Number n) lastTrigger = n.longValue();
            if (lastTrigger == 0 || (now.toEpochSecond() - lastTrigger) >= intervalSeconds) {
                triggered = true;
                triggerReason = "Interval reached (" + intervalSeconds + "s)";
                ctx.setState("scheduled_trigger_last", now.toEpochSecond());
            } else {
                long waitSeconds = intervalSeconds - (now.toEpochSecond() - lastTrigger);
                structured.put("wait_seconds", waitSeconds);
                triggerReason = "Waiting " + waitSeconds + " seconds for next interval";
            }
        } else if (!cron.isBlank()) {
            // Simple cron-like: check if current time matches
            // Format: "minute hour day-of-month month day-of-week"
            try {
                triggered = matchesCron(cron, now);
                triggerReason = triggered ? "Cron schedule matched" : "Cron schedule not matched";
            } catch (Exception e) {
                triggered = false;
                triggerReason = "Invalid cron expression: " + e.getMessage();
                structured.put("cron_error", e.getMessage());
            }
        } else {
            // No schedule specified — trigger immediately
            triggered = true;
            triggerReason = "No schedule specified, triggering immediately";
        }

        if (triggered) {
            structured.put("status", "TRIGGERED");
            structured.put("outcome", "TRIGGERED");
            structured.put("trigger_reason", triggerReason);
            structured.put("triggered_at", now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        } else {
            structured.put("status", "WAITING");
            structured.put("outcome", "WAITING");
            structured.put("trigger_reason", triggerReason);
        }

        ctx.setNodeOutput(node.id(), structured);
        GlobalStatus gs = triggered ? GlobalStatus.SUCCESS : GlobalStatus.AWAITING_INPUT;
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), gs, null, "");
    }

    private void sleepSeconds(long seconds) {
        if (seconds <= 0) return;
        try {
            sleeper.sleep(seconds * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for scheduled trigger", e);
        }
    }

    /**
     * Simple cron matching (minute hour).
     * Supports: "minute hour" or "minute hour day month weekday"
     * Wildcards: * (any), star-slash-n (every n), specific values
     */
    private static boolean matchesCron(String cron, ZonedDateTime now) {
        String[] parts = cron.trim().split("\\s+");
        if (parts.length < 2) return false;

        int minute = now.getMinute();
        int hour = now.getHour();
        int dayOfMonth = now.getDayOfMonth();
        int month = now.getMonthValue();
        int dayOfWeek = now.getDayOfWeek().getValue(); // 1=Monday, 7=Sunday

        if (!matchField(parts[0], minute, 0, 59)) return false;
        if (!matchField(parts[1], hour, 0, 23)) return false;
        if (parts.length > 2 && !matchField(parts[2], dayOfMonth, 1, 31)) return false;
        if (parts.length > 3 && !matchField(parts[3], month, 1, 12)) return false;
        if (parts.length > 4 && !matchField(parts[4], dayOfWeek, 1, 7)) return false;

        return true;
    }

    private static boolean matchField(String field, int value, int min, int max) {
        if (field.equals("*")) return true;
        if (field.startsWith("*/")) {
            int step = Integer.parseInt(field.substring(2));
            return (value - min) % step == 0;
        }
        // Handle comma-separated values
        for (String part : field.split(",")) {
            if (part.contains("-")) {
                String[] range = part.split("-");
                int from = Integer.parseInt(range[0]);
                int to = Integer.parseInt(range[1]);
                if (value >= from && value <= to) return true;
            } else {
                if (Integer.parseInt(part) == value) return true;
            }
        }
        return false;
    }
}