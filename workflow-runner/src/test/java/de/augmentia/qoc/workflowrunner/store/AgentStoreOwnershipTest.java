package de.augmentia.qoc.workflowrunner.store;

import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition.Agent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentStoreOwnershipTest {

    @TempDir
    Path tempDir;

    @Test
    void ownershipFilterIsAppliedInSql() throws Exception {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl("jdbc:sqlite:" + tempDir.resolve("agents.db"));
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    create table agent_definition (
                        id text primary key,
                        name text not null,
                        agent text not null,
                        owner_id text not null default '',
                        created_at text not null default (datetime('now')),
                        updated_at text not null default (datetime('now'))
                    )
                    """);
        }

        SqliteAgentStore store = new SqliteAgentStore(dataSource);
        store.save("alice-agent", agent("alice-agent", "Alice", "alice"));
        store.save("bob-agent", agent("bob-agent", "Bob", "bob"));
        store.save("shared-agent", agent("shared-agent", "Shared", ""));

        assertEquals(List.of("alice-agent", "shared-agent"),
                store.listAll("alice", false).stream().map(Agent::id).sorted().toList());
        assertFalse(store.listAll("alice", false).stream()
                .anyMatch(agent -> agent.id().equals("bob-agent")));
        assertEquals(3, store.listAll("alice", true).size());
        assertTrue(store.listAll("bob", false).stream()
                .anyMatch(agent -> agent.id().equals("bob-agent")));
    }

    private static Agent agent(String id, String name, String owner) {
        return new Agent(id, name, "1.0.0", "", "model", 0.3, 4096, 1.0,
                List.of(), List.of(), List.of(), List.of(), false, true, "", null,
                owner, List.of("*"), "all", List.of(), 10, 1.0, false, List.of(), "");
    }
}
