package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.registry.NodeContributor;
import de.augmentia.qoc.workflowrunner.registry.NodeRegistry;
import de.augmentia.qoc.workflowrunner.runner.DefaultNodeDispatcher;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatcher;

import java.util.Set;

public final class UtilsNodeContributor implements NodeContributor {
    @Override
    public String contributorId() { return "workflow-runner-utils"; }

    @Override
    public String contributorDisplayName() { return "General-Purpose Utility Nodes"; }

    @Override
    public Set<String> contributedNodeIds() {
        return Set.of("node_json_validator", "node_http_request", "node_email_sender",
                "node_file_reader", "node_file_writer", "node_database_query",
                "node_scheduled_trigger", "node_file_json", "node_human_gate_reader",
                "node_json_extract");
    }

    @Override
    public void register(NodeRegistry registry, NodeDispatcher dispatcher) {
        if (!(dispatcher instanceof DefaultNodeDispatcher d)) return;
        d.registerHandler("node_json_validator", new JsonValidatorNode()::handle);
        d.registerHandler("node_http_request", new HttpRequestNode()::handle);
        d.registerHandler("node_email_sender", new EmailSenderNode()::handle);
        d.registerHandler("node_file_reader", new FileReaderNode()::handle);
        d.registerHandler("node_file_writer", new FileWriterNode()::handle);
        d.registerHandler("node_database_query", new DatabaseQueryNode()::handle);
        d.registerHandler("node_scheduled_trigger", new ScheduledTriggerNode()::handle);
        d.registerHandler("node_file_json", new FileJsonNode()::handle);
        d.registerHandler("node_human_gate_reader", new HumanGateReaderNode()::handle);
        d.registerHandler("node_json_extract", new JsonExtractNode()::handle);
    }
}