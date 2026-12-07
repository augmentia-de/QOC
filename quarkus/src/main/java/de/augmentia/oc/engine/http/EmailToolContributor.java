package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@ApplicationScoped
@IfBuildProperty(name = "engine.email.enabled", stringValue = "true")
public class EmailToolContributor implements QuarkusToolContributor {

    @ConfigProperty(name = "engine.email.require-allowlist", defaultValue = "false")
    boolean requireAllowlist;

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        Engine engine = context.engine();
        if (!engine.emailEnabled) return;

        String imapHost = engine.emailImapHost == null ? "" : engine.emailImapHost.orElse("");
        String smtpHost = engine.emailSmtpHost == null ? "" : engine.emailSmtpHost.orElse("");
        if (imapHost.isBlank() && smtpHost.isBlank()) return;
        String configuredRecipients = engine.emailAllowedRecipients == null
                ? "" : engine.emailAllowedRecipients.orElse("");
        if (requireAllowlist && configuredRecipients.isBlank()) {
            Engine.LOG.warn("Email disabled: engine.email.require-allowlist=true but no recipients configured");
            return;
        }

        try {
            Class<?> emailToolClass = Class.forName("de.augmentia.oc.engine.runtime.tool.email.EmailTool");
            Class<?> emailLimitsClass = Class.forName("de.augmentia.oc.engine.runtime.tool.email.EmailLimits");
            Class<?> emailClientClass = Class.forName("de.augmentia.oc.engine.core.port.world.EmailClient");

            JdkEmailClient emailClient = new JdkEmailClient(
                    imapHost.isBlank() ? smtpHost : imapHost,
                    engine.emailImapPort, engine.emailImapSsl, engine.emailImapStarttls,
                    engine.emailImapUser == null ? "" : engine.emailImapUser.orElse(""),
                    engine.emailImapPassword == null ? "" : engine.emailImapPassword.orElse(""),
                    smtpHost.isBlank() ? imapHost : smtpHost,
                    engine.emailSmtpPort, engine.emailSmtpStarttls,
                    engine.emailSmtpUser == null ? "" : engine.emailSmtpUser.orElse(""),
                    engine.emailSmtpPassword == null ? "" : engine.emailSmtpPassword.orElse(""));

            Object emailLimits = emailLimitsClass.getConstructor(
                    int.class, int.class, long.class, int.class, int.class,
                    java.util.List.class, java.util.List.class, int.class, boolean.class)
                    .newInstance(
                            engine.emailMaxRecipients, engine.emailMaxAttachments, engine.emailMaxAttachmentBytes,
                            engine.emailMaxBodyChars, engine.emailMaxSubjectChars,
                            engine.splitCsv(configuredRecipients),
                            java.util.List.of(), engine.emailMaxPerHour, engine.emailAttachmentsEnabled);

            if (imapHost.isBlank() || smtpHost.isBlank()) {
                Engine.LOG.warn("Email: only one of IMAP/SMTP configured; using it for both");
            }
            if (engine.emailReadEnabled && !imapHost.isBlank()) {
                Object fetch = emailToolClass.getMethod("fetchDefinition", emailClientClass).invoke(null, emailClient);
                Object read = emailToolClass.getMethod("readDefinition", emailClientClass, emailLimitsClass).invoke(null, emailClient, emailLimits);
                registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) fetch);
                registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) read);
                if (engine.emailMoveEnabled) {
                    Object move = emailToolClass.getMethod("moveDefinition", emailClientClass).invoke(null, emailClient);
                    registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) move);
                }
            }
            if (!smtpHost.isBlank()) {
                Object send = emailToolClass.getMethod("sendDefinition", emailClientClass, emailLimitsClass, java.nio.file.Path.class)
                        .invoke(null, emailClient, emailLimits, context.workspacePath());
                registry.register((de.augmentia.oc.engine.core.contract.tool.ToolDefinition) send);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            Engine.LOG.debugf("Email addon not available: %s", ignored);
        }
    }
}
