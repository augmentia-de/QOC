package de.augmentia.qoc.workflowrunner.utils;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.augmentia.qoc.workflowrunner.runner.NodeHandler;
import de.augmentia.qoc.workflowrunner.runner.NodeResult;
import de.augmentia.qoc.workflowrunner.runner.WorkflowContext;
import de.augmentia.qoc.workflowrunner.runner.NodeDispatchHelper;
import de.augmentia.qoc.workflowrunner.model.WorkflowDefinition;
import de.augmentia.oc.engine.core.model.TokenCount;
import de.augmentia.qoc.workflowrunner.model.GlobalStatus;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic reader for the Idea-Loop human gate (P0 + Idea-Loop).
 *
 * <p>Reads {@code human-gate.json} from the run workspace, validates the
 * action ({@code NEXT|APPROVE|STOP}), enforces {@code maxRounds}, materialises
 * {@code round-NN.md} (section 1, human instruction) and exposes the result as
 * node output + workflow state.</p>
 */
public final class HumanGateReaderNode implements NodeHandler {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> ACTIONS = Set.of("NEXT", "APPROVE", "STOP");

    @Override
    public NodeResult handle(WorkflowDefinition.Node node, WorkflowDefinition def,
                             WorkflowContext ctx, String input) {
        Map<String, Object> opts = NodeDispatchHelper.mcpOptions(node, input, ctx);
        Path workspace = NodeDispatchHelper.workspace(opts);
        String file = NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "file", "gateFile", "gate_file"), "human-gate.json");
        int maxRounds = Integer.parseInt(NodeDispatchHelper.str(NodeDispatchHelper.optAny(opts, "maxRounds", "max_rounds"), "30"));

        Map<String, Object> structured = new LinkedHashMap<>();
        try {
            Path gateFile = workspace.resolve(file).normalize();
            if (!gateFile.startsWith(workspace)) throw new IllegalArgumentException("path escapes workspace: " + file);
            if (!Files.isRegularFile(gateFile)) throw new IllegalArgumentException("human gate file missing: " + file);

            Object parsed = MAPPER.readValue(Files.readString(gateFile), Object.class);
            if (!(parsed instanceof Map<?, ?> m)) throw new IllegalArgumentException("human-gate.json must be a JSON object");

            Object actionObj = m.get("action");
            String action = (actionObj == null ? "" : String.valueOf(actionObj)).trim().toUpperCase();
            if (!ACTIONS.contains(action)) throw new IllegalArgumentException("invalid action: " + action + " (expected NEXT/APPROVE/STOP)");

            int round = 1;
            Object r = m.get("round");
            if (r instanceof Number n) round = n.intValue();
            else if (r != null) { try { round = Integer.parseInt(String.valueOf(r).trim()); } catch (NumberFormatException ignored) {} }
            if (round < 1) throw new IllegalArgumentException("round must be >= 1");
            if (round > maxRounds) throw new IllegalArgumentException("max rounds exceeded: " + round + " > " + maxRounds);

            Object instrObj = m.get("instruction");
            String instruction = (instrObj == null ? "" : String.valueOf(instrObj)).trim();
            if ("NEXT".equals(action) && instruction.isBlank()) {
                throw new IllegalArgumentException("instruction must not be blank for NEXT");
            }
            Object notesObj = m.get("notes");
            String notes = (notesObj == null ? "" : String.valueOf(notesObj)).trim();

            // Materialise round-NN.md (section 1) only for NEXT and only if absent.
            String roundFile = null;
            if ("NEXT".equals(action)) {
                roundFile = String.format("round-%02d.md", round);
                Path rf = workspace.resolve(roundFile).normalize();
                if (!rf.startsWith(workspace)) throw new IllegalArgumentException("path escapes workspace: " + roundFile);
                if (!Files.exists(rf)) {
                    String content = "# Runde " + round + "\n\n"
                            + "## 1. Direkte Human-Anweisung an Researcher\n"
                            + "- **Auftrag / Fokus:** " + instruction + "\n"
                            + "- **Konkrete Fragen / Suchrichtungen:** (siehe Auftrag)\n"
                            + "- **Zu beachten (Constraints / Ausschlüsse):** " + (notes.isBlank() ? "(keine)" : notes) + "\n\n"
                            + "## 2. Researcher-Ergebnis\n- **Befunde:** \n- **Quellen / Belege:** \n- **Offene Punkte:** \n\n"
                            + "## 3. Validator-Ergebnis\n- **Kernproblem & Zielgruppe:** \n- **MVP-Zuschnitt:** \n- **Validierungs-Check:** \n\n"
                            + "## 4. Kritiker-Ergebnis\n- **Stärkste Gegenargumente & Risiken:** \n- **Ungelöste Kritik:** \n- **Gate-Empfehlung:** \n\n"
                            + "## 5. Human-Gate (nach Lesen aller Dateien)\n- **Aktion:** \n- **Notiz für nächste Anweisung:** \n";
                    Files.writeString(rf, content, StandardCharsets.UTF_8);
                }
            }

            structured.put("status", "SUCCESS");
            structured.put("outcome", "SUCCESS");
            structured.put("action", action);
            structured.put("round", round);
            structured.put("instruction", instruction);
            structured.put("notes", notes);
            structured.put("round_file", roundFile);
            structured.put("gate_file", file);

            ctx.setState("human_action", action);
            ctx.setState("human_round", round);
            ctx.setState("human_instruction", instruction);
            ctx.setState("round_number", round);
        } catch (Exception e) {
            structured.put("status", "ERROR");
            structured.put("outcome", "ERROR");
            structured.put("message", e.getMessage());
        }

        ctx.setNodeOutput(node.id(), structured);
        GlobalStatus gs = "SUCCESS".equals(structured.get("status")) ? GlobalStatus.SUCCESS : GlobalStatus.RETRYABLE_FAILURE;
        return new NodeResult(String.valueOf(structured.get("outcome")), structured, null,
                NodeResult.Status.COMPLETED, null, null, TokenCount.zero(), gs, null, "");
    }
}
