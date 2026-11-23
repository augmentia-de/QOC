package de.augmentia.qoc.workflowrunner.factory.delivery;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Append-only audit record store. Keeps records in memory and optionally
 * appends a JSON line to a file for durability.
 */
public final class AuditLogger {

    private final List<AuditRecord> records = new CopyOnWriteArrayList<>();
    private final Path logFile;

    public AuditLogger() {
        this(null);
    }

    public AuditLogger(Path logFile) {
        this.logFile = logFile;
    }

    public AuditRecord record(AuditRecord record) {
        records.add(record);
        if (logFile != null) {
            try {
                if (logFile.getParent() != null) Files.createDirectories(logFile.getParent());
                String line = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().writeValueAsString(record) + "\n";
                Files.writeString(logFile, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception e) {
                // logging failure must not break the workflow
            }
        }
        return record;
    }

    public List<AuditRecord> all() {
        return List.copyOf(records);
    }

    public int size() {
        return records.size();
    }
}

