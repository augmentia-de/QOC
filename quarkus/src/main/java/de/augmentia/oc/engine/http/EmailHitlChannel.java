package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.HumanTask;
import de.augmentia.oc.engine.core.port.human.HitlChannel;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Properties;
import java.util.logging.Logger;

/**
 * Sends a notification when a durable HITL task opens. Decision and expiry
 * notifications stay in the audit log; only the actionable open event is
 * emailed.
 */
@ApplicationScoped
public class EmailHitlChannel implements HitlChannel {

    private static final Logger LOG = Logger.getLogger(EmailHitlChannel.class.getName());

    @Inject
    @ConfigProperty(name = "engine.approval.email.smtp-host")
    java.util.Optional<String> smtpHost;

    @Inject
    @ConfigProperty(name = "engine.approval.email.smtp-port", defaultValue = "587")
    int smtpPort;

    @Inject
    @ConfigProperty(name = "engine.approval.email.username")
    java.util.Optional<String> username;

    @Inject
    @ConfigProperty(name = "engine.approval.email.password")
    java.util.Optional<String> password;

    @Inject
    @ConfigProperty(name = "engine.approval.email.from")
    java.util.Optional<String> from;

    @Inject
    @ConfigProperty(name = "engine.approval.email.to")
    java.util.Optional<String> to;

    @Inject
    @ConfigProperty(name = "engine.approval.email.starttls", defaultValue = "true")
    boolean starttls;

    @Inject
    @ConfigProperty(name = "engine.approval.base-url", defaultValue = "http://localhost:8090")
    String baseUrl;

    @Override
    public String name() {
        return "email";
    }

    public boolean isConfigured() {
        return smtpHost != null && !smtpHost.orElse("").isBlank()
                && from != null && !from.orElse("").isBlank()
                && to != null && !to.orElse("").isBlank();
    }

    @Override
    public void taskOpened(HumanTask task) {
        if (!isConfigured()) {
            LOG.warning("Email HITL channel not configured; task " + task.id()
                    + " run=" + task.runId() + " node=" + task.nodeId());
            return;
        }
        try {
            Properties props = new Properties();
            props.put("mail.smtp.host", smtpHost.orElse(""));
            props.put("mail.smtp.port", String.valueOf(smtpPort));
            String user = username == null ? "" : username.orElse("");
            props.put("mail.smtp.auth", String.valueOf(!user.isBlank()));
            props.put("mail.smtp.starttls.enable", String.valueOf(starttls));

            Session session = user.isBlank()
                    ? Session.getInstance(props)
                    : Session.getInstance(props, new jakarta.mail.Authenticator() {
                        @Override
                        protected jakarta.mail.PasswordAuthentication getPasswordAuthentication() {
                            return new jakarta.mail.PasswordAuthentication(user,
                                    password == null ? "" : password.orElse(""));
                        }
                    });

            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from.orElse("")));
            for (String recipient : to.orElse("").split(",")) {
                String value = recipient.trim();
                if (!value.isBlank()) {
                    message.addRecipient(Message.RecipientType.TO, new InternetAddress(value));
                }
            }
            message.setSubject("QOC HITL task: " + task.title());
            message.setText(render(task));
            Transport.send(message);
            LOG.info("HITL email sent to " + to.orElse("") + " for task " + task.id());
        } catch (Exception e) {
            LOG.warning("Failed to send HITL email for task " + task.id() + ": " + e.getMessage());
        }
    }

    String render(HumanTask task) {
        String deadline = task.hasDeadline() ? task.deadline().toString() : "none";
        return "A QOC workflow is waiting for a human decision.\n\n"
                + "Task:     " + task.id() + "\n"
                + "Title:    " + task.title() + "\n"
                + "Workflow: " + task.workflowId() + "\n"
                + "Run:      " + task.runId() + "\n"
                + "Node:     " + task.nodeId() + "\n"
                + "Assignee: " + task.assignee() + "\n"
                + "Deadline: " + deadline + "\n\n"
                + "Open the run: " + baseUrl + "/workflow?run=" + task.runId() + "\n";
    }
}
