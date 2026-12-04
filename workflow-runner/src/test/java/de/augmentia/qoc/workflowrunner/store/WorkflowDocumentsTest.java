package de.augmentia.qoc.workflowrunner.store;

import de.augmentia.qoc.workflowrunner.model.WorkflowDocument;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowDocumentsTest {

    @Test
    void roundTripsWithStableHashAndExtensions() {
        WorkflowDefinition workflow = workflow();
        WorkflowDocument document = WorkflowDocuments.withExtensions(
                WorkflowDocuments.create(workflow), Map.of("x-qoc-ui", Map.of("layout", "left-to-right")));

        WorkflowDocument read = WorkflowDocuments.readAndValidate(WorkflowDocuments.write(document));

        assertEquals(WorkflowDocument.FORMAT, read.format());
        assertEquals(WorkflowDocument.SCHEMA_VERSION, read.schemaVersion());
        assertEquals(WorkflowJson.contentHash(workflow), read.contentHash());
        assertEquals("left-to-right",
                ((Map<?, ?>) read.extensions().get("x-qoc-ui")).get("layout"));
    }

    @Test
    void rejectsHashMismatchAndUnknownVersion() {
        WorkflowDocument valid = WorkflowDocuments.create(workflow());
        WorkflowDocument mismatch = new WorkflowDocument(valid.format(), valid.schemaVersion(),
                valid.exportedAt(), "wrong", valid.workflow(), valid.extensions());
        assertTrue(WorkflowDocuments.validate(mismatch).stream()
                .anyMatch(error -> error.contains("contentHash")));

        WorkflowDocument future = new WorkflowDocument(valid.format(), 99,
                valid.exportedAt(), valid.contentHash(), valid.workflow(), valid.extensions());
        assertTrue(WorkflowDocuments.validate(future).stream()
                .anyMatch(error -> error.contains("schemaVersion")));
        assertThrows(IllegalArgumentException.class,
                () -> WorkflowDocuments.readAndValidate(WorkflowDocuments.write(future)));
    }

    private static WorkflowDefinition workflow() {
        return new WorkflowDefinition("wf-doc", "Document", "1.0.0", "draft",
                List.of(node("start", "start"), node("end", "end")),
                List.of(new WorkflowDefinition.Edge("e1", "start", "end", "default", "")),
                List.of(), "");
    }

    private static WorkflowDefinition.Node node(String id, String type) {
        return new WorkflowDefinition.Node(id, type, new WorkflowDefinition.Point(0, 0), data(id));
    }

    private static WorkflowDefinition.NodeData data(String title) {
        return new WorkflowDefinition.NodeData(title, "", false, "human", 3, "",
                List.of(), "all", null, List.of(), "", "", null, "", "", Map.of(), true,
                null, List.of(), false, List.of());
    }
}
