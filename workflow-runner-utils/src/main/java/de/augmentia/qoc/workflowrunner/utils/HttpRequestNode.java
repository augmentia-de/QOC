package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

public final class HttpRequestNode implements NodeHandler {
    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        String url = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "url", "endpoint"), "");
        String method = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "method"), "GET").toUpperCase();
        String body = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "body", "payload"), "");
        int timeout = Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "timeout_seconds", "timeout"), "30"));
        int retries = Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "retries"), "0"));

        Map<String, Object> structured = new LinkedHashMap<>();
        de.augmentia.qoc.workflowrunner.security.HttpEgressPolicy.Decision egress =
                de.augmentia.qoc.workflowrunner.security.HttpEgressPolicy.fromConfig().check(url);
        if (!egress.allowed()) {
            structured.put("status", "EGRESS_BLOCKED");
            structured.put("outcome", "EGRESS_BLOCKED");
            structured.put("reason", egress.reason());
            structured.put("url", url);
            ctx.setNodeOutput(node.id(), structured);
            return new NodeResult("EGRESS_BLOCKED", structured, null,
                    NodeResult.Status.COMPLETED, null, null, TokenCount.zero(),
                    GlobalStatus.POLICY_REJECTED, null, "egress:" + egress.reason());
        }
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(timeout)).build();
            HttpRequest.Builder builder = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(timeout));
            if (!body.isBlank()) {
                builder.header("Content-Type", "application/json");
                builder.method(method, HttpRequest.BodyPublishers.ofString(body));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }
            // Add custom headers
            Object headers = NodeDispatchHelper.optAny(opts, "headers");
            if (headers instanceof Map<?, ?> hmap) {
                for (Map.Entry<?, ?> e : hmap.entrySet()) {
                    builder.header(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
            }

            HttpRequest request = builder.build();
            HttpResponse<String> response = null;
            Exception lastError = null;
            for (int i = 0; i <= retries; i++) {
                try {
                    response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    lastError = null;
                    break;
                } catch (Exception e) {
                    lastError = e;
                    if (i < retries) Thread.sleep(1000);
                }
            }

            if (lastError != null) throw lastError;
            structured.put("status", response.statusCode() < 400 ? "SUCCESS" : "HTTP_ERROR");
            structured.put("outcome", response.statusCode() < 400 ? "SUCCESS" : "HTTP_ERROR");
            structured.put("http_status", response.statusCode());
            structured.put("response_body", response.body());
            // Best-effort JSON parse so downstream conditions/templates can read fields.
            try {
                Object parsed = new com.fasterxml.jackson.databind.ObjectMapper().readValue(response.body(), Object.class);
                structured.put("response_json", parsed);
                if (parsed instanceof Map<?, ?> m) {
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        if (e.getKey() != null) structured.put("response_" + e.getKey(), e.getValue());
                    }
                }
            } catch (Exception ignored) {
                structured.put("response_json", null);
            }
            structured.put("retries_used", retries);
        } catch (Exception e) {
            structured.put("status", "ERROR");
            structured.put("outcome", "ERROR");
            structured.put("message", e.getMessage());
        }

        ctx.setNodeOutput(node.id(), structured);
        GlobalStatus gs = "SUCCESS".equals(structured.get("status")) ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE;
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), gs, null, "");
    }
}