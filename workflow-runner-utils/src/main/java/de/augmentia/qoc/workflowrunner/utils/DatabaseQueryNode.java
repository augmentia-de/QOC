package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;

import java.sql.*;
import java.util.*;

public final class DatabaseQueryNode implements NodeHandler {
    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        String jdbcUrl = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "jdbc_url", "jdbcUrl", "url"), "");
        String username = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "username", "user"), "");
        String password = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "password"), "");
        String query = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "query", "sql"), input);
        boolean isSelect = query.trim().toLowerCase().startsWith("select");

        Map<String, Object> structured = new LinkedHashMap<>();
        try (Connection conn = DriverManager.getConnection(jdbcUrl, username, password)) {
            if (isSelect) {
                try (PreparedStatement ps = conn.prepareStatement(query);
                     ResultSet rs = ps.executeQuery()) {
                    List<Map<String, Object>> rows = new ArrayList<>();
                    ResultSetMetaData meta = rs.getMetaData();
                    int colCount = meta.getColumnCount();
                    while (rs.next()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int i = 1; i <= colCount; i++) {
                            row.put(meta.getColumnName(i), rs.getObject(i));
                        }
                        rows.add(row);
                    }
                    structured.put("status", "SUCCESS");
                    structured.put("outcome", "SUCCESS");
                    structured.put("rows", rows);
                    structured.put("row_count", rows.size());
                }
            } else {
                try (PreparedStatement ps = conn.prepareStatement(query)) {
                    int affected = ps.executeUpdate();
                    structured.put("status", "SUCCESS");
                    structured.put("outcome", "SUCCESS");
                    structured.put("rows_affected", affected);
                }
            }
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