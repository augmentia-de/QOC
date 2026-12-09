package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.adapter.langchain4j.rag.KnowledgeSearchTool;
import de.augmentia.oc.engine.core.port.world.DocumentRetrieval;
import de.augmentia.oc.engine.http.tool.QuarkusToolContributor;
import de.augmentia.oc.engine.http.tool.QuarkusToolContext;
import de.augmentia.oc.engine.runtime.tool.registry.ToolRegistry;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Registers {@code knowledge_search} when the opt-in RAG support is active.
 * Permission, journaling and data policy stay on the normal tool path.
 */
@ApplicationScoped
public class RagToolContributor implements QuarkusToolContributor {

    @Inject
    RagSupport rag;

    @Override
    public void register(ToolRegistry registry, QuarkusToolContext context) {
        DocumentRetrieval retrieval = rag.retrieval();
        if (retrieval == null) return;
        registry.register(KnowledgeSearchTool.definition(retrieval));
    }
}
