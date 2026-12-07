package de.augmentia.oc.engine.http;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent;
import de.augmentia.qoc.workflowrunner.store.AgentStorePort;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@QuarkusTest
class AgentCatalogueWorkflowMergeTest {

    @Inject
    AgentCatalogue catalogue;

    @Inject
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
