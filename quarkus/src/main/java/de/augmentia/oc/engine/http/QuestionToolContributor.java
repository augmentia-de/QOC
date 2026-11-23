package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.meta.QuestionTool;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import io.quarkus.arc.properties.IfBuildProperty;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
@IfBuildProperty(name = "engine.addon.question.enabled", stringValue = "true")
public class QuestionToolContributor implements QuarkusToolContributor {

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        Engine engine = context.engine();
        if (engine.questionSource == null) return;
        int qMaxRetries = engine.questionAutoRetry ? engine.questionMaxRetries : 0;
        long qTimeout = engine.questionTimeoutSeconds;
        registry.register(QuestionTool.definition(new QuestionTool(engine.questionSource, qMaxRetries, qTimeout)));
    }
}
