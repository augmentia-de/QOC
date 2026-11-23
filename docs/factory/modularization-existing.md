# Modularisierung bestehender QOC-Teile (engine-addon-*)

**Status:** Plan (2026-11-23)
**Bezug:** `docs/temp/addon-architecture-analysis.md`, `docs/temp/addon-migration-implementation-guide.md`

## Ziel

Bestehende optionale engine-Teile (Decision, Provenance, Guardrails, A2A, Memory, Undo)
in eigene Maven-Module auslagern, analog zu `engine-addon-web`/`worktree`,
damit sie über SPI + ServiceLoader dynamisch geladen werden und beim
Native-Build selektiv ein-/ausgeschlossen werden können.

## Kandidaten (bestehender Code)

| Modul | Quell-Packages | Schwere Deps | NoOp-Fallback vorhanden? |
|---|---|---|---|
| `engine-addon-memory` | `adapter/memory/`, `adapter/sql/SqlMemoryStore`, `runtime/tool/memory/`, `runtime/memory/` | keine (SQL über engine) | ✅ NoOpMemoryStore |
| `engine-addon-decision` | `runtime/provider/client/TypeSafeDecisionAdapter`, `SystemOneHttpClient`, `runtime/decision/*` (Triage, LoopDetector) | keine (HTTP über SystemOneHttpClient) | ✅ NoOpDecisionModel |
| `engine-addon-provenance` | `adapter/sql/SqlProvenanceStore`, `adapter/sqlite/SqliteProvenanceStore`, `runtime/provenance/*` | keine | ✅ NoOpProvenanceStore |
| `engine-addon-guardrails` | `runtime/guardrail/BuiltInGuardrails` | keine | ✅ (Registry leer) |
| `engine-addon-undo` | `runtime/tool/undo/*` | keine | ✅ (keine undo-Tools) |
| `engine-addon-a2a` | `http/a2a/*` (Quarkus-seitig) | Quarkus A2A | Quarkus-Extension-Pattern |

## Voraussetzung: ToolContributor-SPI (Phase 1 ✅, Phase 2–4 ausstehend)

Die Addon-Migration ist bereits in `docs/temp/addon-migration-implementation-guide.md`
detailliert beschrieben (Phasen 1–4). Phase 1 (SPI) ist implementiert.
Phase 2 (Addon-Contributors als Packages) und Phase 3 (Maven-Module) stehen aus.

## Zusätzliche Schritte für Decision/Provenance/Guardrails

Diese drei nutzen das `ExtensionPorts`-Pattern (NoOp-Defaults), aber sind
aktuell direkt im `engine`-Modul kompiliert. Um sie als Module auszulagern:

1. **SPI erweitern:** `ExtensionPortContributor` neben `ToolContributor`:
   ```java
   public interface ExtensionPortContributor {
       void contribute(ExtensionPorts.Builder builder, EngineConfig config);
       default boolean enabled(EngineConfig config) { return true; }
   }
   ```
2. **Engine.create** lädt Contributors via ServiceLoader und baut `ExtensionPorts`.
3. **Modul verschieben:** Code in `engine-addon-decision/` etc., mit
   `META-INF/services/...ExtensionPortContributor`.
4. **NoOp-Fallback:** Wenn Modul fehlt → NoOp (wie heute).

## Aufwand

| Phase | Inhalt | Aufwand |
|---|---|---|
| Phase 2 (Addon-Contributors als Packages) | Web, Worktree als Contributor-Klassen | 2–4 Tage |
| Phase 3 (Maven-Module + Native-Profile) | Modul-Split, ServiceLoader, Native-Profile | 3–7 Tage |
| Phase 4 (Quarkus-Addons build-time) | CDI `@IfBuildProperty` | 3–5 Tage |
| ExtensionPort-SPI + Decision/Provenance/Guardrails | Neue SPI + 3 Module | 3–5 Tage |

**Gesamt:** ~2–3 Wochen für vollständige Modularisierung der bestehenden Teile.

## Auswirkung auf Chat

Siehe `docs/factory/externalization-audit.md` Abschnitt 1–2. Chat-Kern bleibt
immer verfügbar; optionale Features degradieren graceful (NoOp/Tool fehlt).
Kein Funktionsverlust im Standardbetrieb (`engine-all`-Aggregator bündelt alles).

## Nächster Schritt

Phase 2 der Addon-Migration umsetzen: `WebToolContributor` und
`WorktreeToolContributor` als Klassen extrahieren (noch im `engine`-Modul),
dann Phase 3 (Modul-Split). Oder zuerst die `ExtensionPortContributor`-SPI
für Decision/Provenance/Guardrails.
