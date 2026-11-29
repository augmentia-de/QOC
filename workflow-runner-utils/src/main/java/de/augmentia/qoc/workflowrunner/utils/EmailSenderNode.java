package de.augmentia.qoc.workflowrunner.utils;

import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.util.*;

public final class EmailSenderNode implements NodeHandler {
    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        String smtpHost = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "smtp_host", "smtpHost", "host"), "localhost");
        int smtpPort = Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "smtp_port", "smtpPort", "port"), "587"));
        String username = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "username", "user"), "");
        String password = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "password"), "");
        String from = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "from", "sender"), "noreply@example.com");
        String to = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "to", "recipient"), "");
        String subject = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "subject"), "");
        String body = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "body", "content", "text"), input);
        boolean useTls = Boolean.parseBoolean(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "tls", "use_tls", "useTls"), "true"));

        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Properties props = new Properties();
            props.put("mail.smtp.host", smtpHost);
            props.put("mail.smtp.port", String.valueOf(smtpPort));
            props.put("mail.smtp.auth", String.valueOf(!username.isBlank()));
            if (useTls) {
                props.put("mail.smtp.starttls.enable", "true");
            }

            Session session;
            if (!username.isBlank()) {
                session = Session.getInstance(props, new Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        return new PasswordAuthentication(username, password);
                    }
                });
            } else {
                session = Session.getInstance(props);
            }

            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from));
            message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to));
            message.setSubject(subject);
            message.setText(body);

            Transport.send(message);
            structured.put("status", "SENT");
            structured.put("outcome", "SENT");
            structured.put("to", to);
            structured.put("subject", subject);
        } catch (Exception e) {
            structured.put("status", "ERROR");
            structured.put("outcome", "ERROR");
            structured.put("message", e.getMessage());
        }

        ctx.setNodeOutput(node.id(), structured);
        GlobalStatus gs = "SENT".equals(structured.get("status")) ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE;
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), gs, null, "");
    }
}