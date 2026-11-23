package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.meta.SessionTools;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;

@ApplicationScoped
@IfBuildProperty(name = "engine.addon.sessions.enabled", stringValue = "true")
public class SessionToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        Engine engine = context.engine();
        SessionTools.SessionControl sessionControl = new SessionTools.SessionControl() {
            @Override
            public String rename(SessionId session, String title) {
                return engine.renameSession(session, title);
            }

            @Override
            public String move(SessionId session, String directory) {
                return engine.moveSession(session, directory);
            }

            @Override
            public List<SessionTools.ModelSummary> models() {
                return engine.modelSummaries();
            }
        };
        registry.register(SessionTools.rename(sessionControl));
        registry.register(SessionTools.move(sessionControl));
        registry.register(SessionTools.models(sessionControl));
    }
}
