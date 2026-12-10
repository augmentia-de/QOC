package de.augmentia.qoc.host;

import de.augmentia.oc.engine.http.AgentCatalogue;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Ported from the Quarkus host: workflow-store agents are visible to the catalogue. */
class AgentCatalogueWorkflowMergeTest extends SpringHttpTestSupport {

    @Autowired
    AgentCatalogue catalogue;

    @Autowired
    AgentStorePort store;

    @Test
    void workflowStoreAgentsAreVisibleToTheCatalogue() {
        String id = "db-merge-" + UUID.randomUUID().toString().substring(0, 8);
        Agent agent = new Agent(id, "DB Merge Agent", "1.0.0", "test", "test-model",
                0.2, 2048, 1.0, List.of("read"), List.of(), List.of(), List.of(),
                false, true, "DB-authored prompt", null, "tester", List.of("user"),
                "subagent", List.of(), 5, 1.0, false, List.of(), "");
        try {
            store.save(id, agent);
            catalogue.reload();

            assertThat(catalogue.config("DB Merge Agent")).isNotNull();
            assertThat(catalogue.config("DB Merge Agent").system()).isEqualTo("DB-authored prompt");
            assertThat(catalogue.list())
                    .anyMatch(candidate -> candidate.name().equals("DB Merge Agent"));
            assertThat(catalogue.isSubagent("DB Merge Agent")).isTrue();
        } finally {
            store.delete(id);
            catalogue.reload();
        }
    }
}
