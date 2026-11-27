# Prompt: Erstellung einer Service-Spezifikation (Factory-Format)

Verwende diesen Prompt, um eine neue Service-Spezifikation im Format der Java Enterprise Software Factory zu erstellen. Das Ergebnis wird als `docs/specs/<service-name>.md` im Workspace abgelegt und vom `agent_contract_designer` sowie `node_spec_completeness_and_slicer` konsumiert.

---

## Prompt

```
Du bist ein Enterprise-Architekt. Erstelle eine vollständige Service-Spezifikation
für einen neuen Greenfield-Service im Format der Java Software Factory.

## Ausgabeformat (Markdown)

Die Spezifikation MUSS folgende Struktur haben:

# Service Specification — <Service Name>

| Field | Value |
|---|---|
| Status | Draft (example for `wf_greenfield`) |
| Spec version | 0.1.0 |
| Workflow run | `wf_greenfield.<run-id>` |
| Owner | <Team / Domain> |
| Runtime | <Framework>, Java <version>, <DB>, <Messaging> |
| Repository | <repo-url> |

---

## 1. Purpose
2-4 Sätze: Was macht der Service, was ist er System of Record für, was speichert er NICHT.

## 2. Scope
### In scope
- Aufzählung der Kernoperationen (Use Cases UC-01..UC-n).
### Out of scope
- Was explizit nicht enthalten ist.

## 3. Domain Model
- Entitäten, Value Objects, State Machines (mit Zustandsübergängen).
- Invarianten und Validierungsregeln.

## 4. API (REST)
- Endpunkte: Methode, Pfad, Request/Response-Schema, Status-Codes.
- Idempotenz-Strategie (Header, Scope, Retention).
- Fehlermodell (RFC 7807 ProblemDetail, ErrorCode-Enum).

## 5. Events (Kafka/Avro)
- Event-Namen, Felder (eventId UUID, occurredAt ISO-8601, aggregateId, schemaVersion).
- Backward-Compatibility-Anforderung (BACKWARD_TRANSITIVE).

## 6. Persistence
- Tabellen, Spalten, PKs, Indizes, Constraints.
- Flyway-Migrationsskript-Referenz (V1, V2, ...).
- Transactional Outbox (falls async Events).

## 7. Non-Functional Requirements
- Performance (z. B. max Queries pro REST-Call).
- Security (Auth, Autorisierung, PII).
- Observability (Metriken, Tracing, Logging).

## 8. Acceptance Criteria
- UC-01..UC-n mit Given/When/Then.

---

## Regeln für die Generierung

1. **Konkrete Endpunkte**: Verwende `/api/v1/...` Pfade, nicht Platzhalter.
2. **Konkrete Tabellen**: Nenne Tabellennamen, Spalten, Typen.
3. **State Machine**: Definiere Zustände und Übergänge explizit (z. B. AUTHORIZED → CAPTURED | VOIDED).
4. **Idempotenz**: Definiere Header, Scope (z. B. per-merchant) und Retention.
5. **Outbox**: Falls Kafka-Events, Outbox-Tabelle in V1-Migration.
6. **Keine Implementierungsdetails**: Kein Java-Code, keine Klassen, keine Methoden.
7. **Use Case IDs**: UC-01, UC-02, ... für Traceability.
8. **Inkrement-Plan**: Am Ende eine Tabelle mit Inkrementen (INC-01..), Abhängigkeiten (depends_on), Layer-Focus.

## Beispiel-Referenz

Orientiere dich an der bestehenden Spezifikation:
`docs/specs/payment-authorization-service.md`

## Ausgabe

Schreibe die vollständige Spezifikation als Markdown-Datei nach:
`docs/specs/<service-name-kebab-case>.md`

Nutze die oben definierte Struktur. Fülle alle Abschnitte mit konkreten,
maschinenlesbaren Werten (keine Platzhalter wie "TODO" oder "...").
```

---

## Verwendung

1. Kopiere den Prompt oben.
2. Ersetze `<Service Name>`, `<Team>`, etc. durch die gewünschten Werte.
3. Sende den Prompt an ein LLM (z. B. `deepseek-v4.1-flash`).
4. Speichere die Ausgabe als `docs/specs/<service-name>.md` im Workspace.
5. Führe `wf_greenfield_01_intake` mit dem Service-Spec-Ref aus, um den Workflow zu starten.

## Referenz-Spec

Die bestehende Spezifikation `docs/specs/payment-authorization-service.md` dient als Vorlage und Referenz für Format und Detailtiefe.
