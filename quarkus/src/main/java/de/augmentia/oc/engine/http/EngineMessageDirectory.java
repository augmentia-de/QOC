package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.ProjectId;
import de.augmentia.oc.engine.core.model.SessionInfo;
import de.augmentia.qoc.team.port.MessageDirectory;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * {@link MessageDirectory} over the engine conversation store. A message
 * counts as a person message only when it is a {@link Message.UserMessage} in
 * a session of the requested project.
 */
@ApplicationScoped
public class EngineMessageDirectory implements MessageDirectory {

    @Inject
    Engine engine;

    @Override
    public boolean isPersonMessage(MessageId id, ProjectId project) {
        if (id == null || project == null) return false;
        for (SessionInfo info : engine.listSessions()) {
            if (!project.equals(info.projectId())) continue;
            for (Message message : engine.messages(info.id())) {
                if (message.id().equals(id)) {
                    return message instanceof Message.UserMessage;
                }
            }
        }
        return false;
    }
}
