# LangSmith-Tracing für QOC

> **Status:** Entwurf (2026-12-08)
> **Scope:** `engine`, `quarkus`, `workflow-runner`, DB-Projektion, Observability-UI
> **Basis:** Audit von DB-Schema, Event-Journal, Logging, LLM-Trace, OTel und UI (HEAD `f61961c3`)
> **Nicht-Ziele:** Vollständige LangSmith-Plattform-Parität, Ersatz des Event-Journals, Self-hosted SmithDB in QOC

## Ziel

QOC soll Agent-Ausführungen so erfassen, dass sie wie in LangSmith als
verschachtelter Trace-Baum inspectierbar sind:

- ein Turn / Workflow-Run als **Trace**
- Step, Tool, Workflow-Node als **Runs/Spans**
- Multi-Turn-Sessions als **Thread**
- Inputs, Outputs, Latenz, Tokens, Kosten, Status und Fehler pro Run
- Korrelation zwischen Event-Journal, Anwendungslog und LLM-Roh-Trace
- optionaler Export nach LangSmith über OpenTelemetry

Der Event-Journal bleibt die Source of Truth. LangSmith und eine lokale
Trace-Projektion sind nachgelagerte Sichten.

## LangSmith-Funktionsumfang (Referenz)

LangSmith strukturiert Observability-Daten als:

- **Run/Span:** einzelner LLM-, Tool-, Retriever- oder Chain-Schritt
- **Trace:** Baum aller Runs einer Operation
- **Thread:** Folge von Traces einer Multi-Turn-Session
- **Trajectory:** flache, geordnete Message-Sicht eines Threads
- **Run-Typen:** `chain`, `llm`, `embedding`, `prompt`, `tool`, `retriever`, `parser`

Wesentliche Funktionen:

- Trace-Baum mit Inputs/Outputs, Latenz, Token, Kosten, First-Token-Zeit und Fehlern
- Tags, Metadata, User-ID, Attachments
- Volltext-/JSON-/Trajectory-Queries, Dashboards und Alerts
- Feedback, Annotation Queues, Datasets, Experimente
- Offline-/Online-Evaluation, Code-Evaluatoren, LLM-as-Judge, Pairwise
- Sampling, Conditional Tracing, Input-/Output-/Metadata-Masking, Secret-Redaction
- OpenTelemetry-Ingestion über OTLP; Java-SDK (Beta) und `RunTree`/`traceable`
- Self-hosted Betrieb mit PostgreSQL, Redis, Object Storage und optional SmithDB
- Begrenzung: maximal 25.000 Runs pro Trace; Trace-Retention ist tarifabhängig

Quellen:

- [Observability Concepts](https://docs.langchain.com/langsmith/observability-concepts)
- [Run Data Format](https://docs.langchain.com/langsmith/run-data-format)
- [Trace with OpenTelemetry](https://docs.langchain.com/langsmith/trace-with-opentelemetry)
- [Mask sensitive data](https://docs.langchain.com/langsmith/mask-inputs-outputs)
- [Sampling](https://docs.langchain.com/langsmith/sample-traces)
- [LangSmith Java SDK](https://github.com/langchain-ai/langsmith-java)
- [Self-hosted LangSmith](https://docs.langchain.com/langsmith/self-hosted)

## QOC-Ist-Zustand

### DB: Event-Journal als natürliche Trace-Quelle

Zentrale Tabelle (`engine/src/main/resources/db/migration/V1__engine.sql`):

```sql
event(
  id bigserial,
  aggregate_id text,      -- Session-ID
  seq bigint,             -- gapless pro Session
  type text,              -- SessionEvent-Typ
  version int,
  data jsonb,             -- vollständige Payload
  created_at timestamptz
)
unique(aggregate_id, seq)
```

Relevante Event-Typen
(`engine/src/main/java/de/augmentia/oc/engine/core/model/SessionEvent.java`):

| Bereich | Events | Trace-Nutzen |
|---|---|---|
| Turn | `ExecutionStarted/Succeeded/Failed/Interrupted` | Trace-Rahmen |
| LLM-Step | `StepStarted`, `StepStreamed`, `StepEnded`, `StepFailed` | Run-Typ `llm`, Startzeit, Kosten, Tokens |
| Tool | `ToolInputStarted/Ended`, `ToolCalled`, `ToolSucceeded/Failed` | Run-Typ `tool`, Input/Output/Fehler |
| Workflow | `WorkflowRunStarted/Resumed/Finished/Failed` | Root-Run, Status, Parent-Run |
| Workflow-Node | `WorkflowNodeStarted/Completed/Failed` | Kind-Run, Versuch, Output, Child-Session |
| HITL | `PermissionDecided`, `QuestionAnswered` | Approval-/Question-Spans |
| Compaction/Retry | `Compaction*`, `RetryScheduled` | eigene Runs oder Events |
| Nutzung | `UsageRecorded` | Kosten/Tokens |

Bereits vorhandene Hierarchie-Anker:

- `StepStarted.assistantMessageId`
- `ToolCalled.assistantMessageId`, `ToolCalled.callId`
- `WorkflowRunStarted.runId`, `parentRunId`, `parentNodeId`
- `WorkflowNodeCompleted.childSessionId`
- `SessionForked` mit Parent-Session
- `session_message.parent_id` für den Message-Baum
- `SessionTreeService` projiziert bereits einen Message-Tree

Weitere DB-Tabellen:

| Tabelle | Trace-Relevanz |
|---|---|
| `session_message` | Conversation-/Trajectory-Projektion; Assistant-Cost/Tokens/Errors; ToolCards |
| `tool_output` | Artefakte mit `session_id`, `artifact_id`, `media_type`, `sha256`, `size` |
| `provenance_record` | Prompt-Hash, Context-Blocks, Tool-Result-IDs, Modell-Ref |
| `pending_approval`, `question_request`, `human_task` | HITL-Zustand und Deadline |
| `workflow_definition/version`, `agent_definition` | Spec, Version, Content-Hash |
| `tool_result_cache` | Idempotenz, kein Trace-Store |

**Lücken:**

- Keine expliziten `trace_id`, `run_id`, `parent_run_id`, `dotted_order`.
- Keine Run-Typen oder Status-Spalten.
- Keine explizite Endzeit pro Span; Ende nur über `event.created_at` ableitbar.
- Kein Index auf `type`, `created_at` oder JSON-Feldern.
- Globale Trace-Suche wäre ein Full Scan.
- Event-Retention: effektiv max. 7 Tage (Audit-/Session-Retention), danach Löschung.
- Exakter LLM-Prompt ist nicht im Event-Journal gespeichert.

### Logging

Vorhanden:

- JSON-Logging für Konsole/Datei (`ENGINE_LOG_JSON`)
- Datei-Rotation 2 MiB × 10
- `CorrelationContext` mit `requestId`/`sessionId`; MDC mit
  `correlation_id` und `session_id` im Prompt-Pfad
- LLM-Roh-Trace (`RotatingLlmTrace`): Request, Response, Text, Reasoning,
  Tool-Calls, Finish/Usage, Provider-/Transportfehler
- Admin-Endpoint `GET /api/llm/trace` und UI `LlmTracePage`/`LlmTracePanel`

Lücken:

- LLM-Trace enthält keine Session-/Run-/Trace-ID und ist nicht mit dem
  Event-Journal korrelierbar.
- LangChain4j-Provider erhält aktuell keinen `LlmTrace`.
- Keine Maskierung/Redaction, kein Sampling.
- LLM-Trace ist admin-only; Event-SSE unterliegt dem SessionAccessGuard.

### OpenTelemetry

Vorhanden:

- Quarkus-OTel-SDK ist konfiguriert, aber standardmäßig deaktiviert
  (`quarkus.otel.enabled=false`, `traces/metrics/logs=false`)
- Zwei Spans: `engine.prompt` und `permission.assert`
- `TracerProvider`-Port existiert, wird in `QocEngine` gespeichert, aber nicht
  für Step-/Tool-/Workflow-Spans verwendet
- `TracerProvider.startSpan` ignoriert derzeit die Attribute

Lücken:

- Keine Step-, Tool-, Workflow-Node-, Compaction- oder HITL-Spans.
- Keine OTel-Context-Propagation in MDC (`trace_id`/`span_id` fehlen in Logs).
- Keine Export-Konfiguration nach LangSmith.

### Metriken und Live-Events

- `EngineMetrics`: Counter für Prompts, Completed, Busy, Failed, Cancelled,
  ToolCalls, Compactions; Micrometer-Anbindung.
- `/api/metrics` admin-only.
- Keine Latenz-Histogramme, First-Token-Zeit oder Per-Run-Kosten.
- SSE `GET /api/event?session=...` mit Replay und Live-Buffer.
- Kein Trace-Baum, keine globale Run-Suche, keine Feedback-/Dataset-UI.

## Mapping: LangSmith ↔ QOC

| LangSmith | QOC-Quelle | Aufwand |
|---|---|---|
| Thread | `session.id`; `WorkflowRunStarted.runId` | direkt |
| Trace | `ExecutionStarted..Succeeded` / `WorkflowRun*` | leicht |
| Run/Span | `SessionEvent`-Zeile | leicht, IDs fehlen |
| Run-Typ `llm` | `Step*` | leicht |
| Run-Typ `tool` | `Tool*` + `ToolCard` | leicht |
| Run-Typ `chain` | `WorkflowNode*`, `Execution*` | leicht |
| Inputs/Outputs | Workflow-/Node-Output, Tool-Input/Content, Messages | weitgehend |
| Exakter LLM-Prompt | nur Roh-LLM-Log | mittel, Korrelation fehlt |
| Start/Ende/Latenz | `StepStarted.started`, `WorkflowNodeStarted.time`, `created_at` | leicht |
| Token/Kosten | `StepEnded`, `AssistantMessage`, `UsageRecorded` | gut |
| Fehler/Status | `*Failed`, `SessionError` | gut |
| Parent/Hierarchie | `assistantMessageId`, `runId`, `parentRunId`, `parentNodeId`, `childSessionId`, `session_message.parent_id` | leicht |
| Dotted Order | aus Zeit + Run-ID konstruierbar | mittel |
| Tags/Metadata | Owner, Project, Agent, Modell, Workflow-Hash | teilweise |
| User | `ownerId` | vorhanden |
| Attachments | `tool_output`, ArtifactRefs | teilweise |
| Feedback/Datasets/Eval | nicht vorhanden | fehlt |
| Suche/Dashboards | nur Session-Replay/Rohlog | fehlt |
| Masking/Sampling | nicht vorhanden | leicht über Collector/SDK |
| Retention | 7 Tage Events, 40 MiB LLM-Log | zu kurz für LangSmith-Datasets |

## Architekturentscheidung

**Empfehlung: local-first, OTel-first, LangSmith optional als Senke.**

1. Der Event-Journal bleibt Source of Truth.
2. Eine lokale `trace_run`-Projektion liefert Trace-Baum, Suche und UI,
   unabhängig von einem externen Anbieter.
3. QOC emittiert OTel-Spans für Prompt, Step, Tool und Workflow.
4. Ein OTel-Collector übernimmt Batching, Redaction, Sampling und Fanout
   nach LangSmith und optional Grafana/Tempo.
5. LangSmith erhält nur explizit exportierte, maskierte Daten.

Der direkte Einsatz des LangSmith-Java-SDK ist für QOC nicht erste Wahl:
Das SDK ist Beta, die Traceable-Schicht ist weniger providerneutral, und ein
Collector bietet Redaction/Fanout ohne Kopplung an die Engine.

## Arbeitspakete

### LT-01 – Trace-IDs und Korrelation

**Ziel:** Jede Trace-/Span-Einheit ist stabil identifizierbar und mit Logs,
LLM-Trace und Event-Journal korrelierbar.

**Änderungen:**

1. Deterministische ID-Fabrik:
   - `thread_id = session.id`
   - `trace_id` = Execution- oder Workflow-Run
   - `run_id` = UUIDv5 aus Session, Run-Typ und fachlicher ID
     (`assistantMessageId`, `callId`, `nodeId`, `runId`)
   - `parent_run_id` aus Message-, Run- oder Node-Bezug
   - `dotted_order` aus Startzeit und Parent-Prefix
2. `CorrelationContext` um `traceId`/`runId`/`spanId` erweitern.
3. MDC im Prompt-, Step- und Tool-Pfad mit `trace_id`, `span_id`, `run_id`
   füllen; nach dem Turn zuverlässig leeren.
4. `LlmTrace.request/response` um Korrelationskontext erweitern oder den
   vorhandenen `CorrelationContext` im Adapter lesen.
5. `RotatingLlmTrace` schreibt `session_id`, `request_id`, `trace_id`,
   `run_id` in den Header jedes Eintrags.
6. LangChain4j-Provider an `LlmTrace` anbinden.

**Tests:**

- Unit-Test: IDs sind bei wiederholter Projektion identisch.
- Unit-Test: Parent-/Dotted-Order-Bildung für Step/Tool/Workflow.
- Integrationstest: ein Prompt mit Tool-Call erzeugt korrelierte
  Log-, LLM-Trace- und Event-Datensätze.
- Test: LangChain4j-Pfad schreibt in den LLM-Trace.
- Test: MDC ist nach Turn-Ende leer.

**Akzeptanz:** Eine Run-ID aus dem Log ist im Event-Journal und im
LLM-Trace wiederfindbar.

### LT-02 – Lokale Trace-Projektion und API

**Ziel:** Trace-Baum, Suche und UI ohne externe Abhängigkeit.

**DB-Skizze (neue Migration):**

```sql
create table trace_run (
  run_id             text primary key,
  trace_id           text not null,
  parent_run_id      text,
  dotted_order       text not null,
  thread_id          text not null,
  session_id         text not null,
  run_type           text not null,
  name               text not null,
  status             text not null,
  start_time         timestamptz not null,
  end_time           timestamptz,
  first_token_at     timestamptz,
  inputs             jsonb,
  outputs            jsonb,
  error              text,
  tags               text[] not null default '{}',
  metadata           jsonb not null default '{}',
  prompt_tokens      int,
  completion_tokens  int,
  total_cost         numeric(18,6),
  created_at         timestamptz not null default now(),
  updated_at         timestamptz not null default now()
);

create index trace_run_trace on trace_run (trace_id, dotted_order);
create index trace_run_thread on trace_run (thread_id, start_time);
create index trace_run_session on trace_run (session_id, start_time);
create index trace_run_type_status on trace_run (run_type, status, start_time);

create table trace_feedback (
  id          bigserial primary key,
  run_id      text not null references trace_run(run_id) on delete cascade,
  key         text not null,
  score       double precision,
  value       text,
  comment     text,
  source      text,
  created_at  timestamptz not null default now()
);
create index trace_feedback_run on trace_feedback (run_id, key);
```

**Projektionsregeln:**

| Trace-Einheit | Quelle | Run-Typ |
|---|---|---|
| Turn | `ExecutionStarted..Succeeded/Failed` | `chain` |
| LLM-Step | `StepStarted..StepEnded/Failed` | `llm` |
| Tool | `ToolCalled..ToolSucceeded/Failed` | `tool` |
| Workflow-Run | `WorkflowRunStarted..Finished/Failed` | `chain` |
| Workflow-Node | `WorkflowNodeStarted..Completed/Failed` | `chain`/`tool` je Node-Typ |
| Subworkflow | `WorkflowNodeCompleted.childSessionId` | `chain` |

- Projektion ist idempotent (`upsert`) und replay-fähig.
- Watermark pro Session (`event.seq`), damit Neustarts keine Lücken erzeugen.
- Status: `PENDING`, `SUCCESS`, `ERROR`.
- Tags: `session`, `owner`, `project`, `agent`, `model`, `workflow`, `node`.
- Metadata: Session-Metadata, Workflow-Content-Hash, Agent-Config-Hash,
  Node-Typ, Versuch, `executed`.
- Prompt-Hash aus `provenance_record` als Metadata, keine Rohprompts
  standardmäßig in `trace_run`.

**API/UI:**

- `GET /api/traces?session=...&thread=...&limit=...`
- `GET /api/traces/{runId}` inklusive Kinder
- `GET /api/traces/{runId}/feedback`
- `POST /api/traces/{runId}/feedback`
- UI: Trace-Baum, Run-Detail, Latenz/Tokens/Kosten, Fehler, Kinder.
- Bestehende `LlmTracePage` bleibt als Rohdatenansicht erhalten.

**Tests:**

- Projektor-Fixture: Execution + Step + Tool + Workflow-Node ergibt korrekten Baum.
- Replay/Idempotenz: doppelte Events erzeugen keine Duplikate.
- Status-/Run-Typ-Mapping.
- API-Tests für Session-/Thread-Filter und unbekannte Run-ID.
- Retention-Test für `trace_run`.
- Bestehende Event-/Message-Projektion bleibt unverändert.

**Akzeptanz:** Ein Prompt mit Tool-Call und ein Workflow-Run sind als
Trace-Baum über die API und UI sichtbar.

### LT-03 – OTel-Instrumentierung und LangSmith-Export

**Ziel:** QOC kann Spans an einen OTel-Collector und optional an LangSmith
senden, ohne die Engine an LangSmith zu koppeln.

**Änderungen:**

1. `engine.prompt` als Root-Span beibehalten und erweitern:
   - `langsmith.span.kind=chain`
   - `langsmith.metadata.thread_id`
   - `langsmith.metadata.user_id`
   - `gen_ai.request.model`
2. Neue Spans:
   - `engine.step` (`llm`): Modell, Finish, Tokens, Fehler, Start/Ende
   - `engine.tool` (`tool`): Toolname, Input, Output, Fehler, `executed`
   - `workflow.run` (`chain`): Run-ID, Workflow-ID, Content-Hash
   - `workflow.node` (`chain`/`tool`): Node-ID, Typ, Versuch, Status
   - `engine.compaction`, `engine.hitl` optional
3. Parent-Beziehungen über OTel-Context; bei Virtual Threads und Subagents
   explizit `Context` weiterreichen.
4. `TracerProvider` entweder vollständig implementieren (Attribute setzen,
   Context) oder durch direkte OTel-Nutzung in `Engine`/`QocEngine` ersetzen.
5. Export-Konfiguration:
   - `QOC_TRACING_ENABLED` (default `false`)
   - `OTEL_EXPORTER_OTLP_ENDPOINT`
   - `LANGSMITH_OTEL_ENDPOINT`/Collector-Endpoint
   - `LANGSMITH_AGENT_ID`, `LANGSMITH_AGENT_ENVIRONMENT`
   - API-Key nur über Secret/Env, nie in Logs
6. Collector-Konfiguration mit:
   - OTLP-Receiver
   - Redaction-Processor für `gen_ai.prompt`/`gen_ai.completion`,
     Credentials und PII
   - Sampling
   - Fanout zu LangSmith und optional Grafana/Tempo

**Wichtig:** Eltern-Spans müssen vor Kindern exportiert werden. Bei
Collector-Batching Root-Span zuerst senden oder `langsmith.is_root` nur
bewusst einsetzen.

**Tests:**

- In-Memory-OTel-Exporter: Span-Namen, Elternschaft, Attribute.
- Trace-Baum für Prompt → Step → Tool.
- Workflow-Run → Node → Agent-Step → Tool.
- Context-Propagation über Virtual Thread/Subagent.
- Redaction-Test: Prompt/Token erscheinen nicht im exportierten Span.
- Failure-Test: Collector nicht erreichbar, Prompt läuft weiter.

**Akzeptanz:** Ein aktivierter Collector erhält einen vollständigen,
maskierten Trace-Baum; deaktivierte Konfiguration ändert das Laufzeitverhalten
nicht.

### LT-04 – Prompt-Capture und LLM-Trace-Vervollständigung

**Ziel:** Der exakte LLM-Input ist einem Step zuordenbar, ohne ihn
standardmäßig dauerhaft in der DB zu speichern.

**Änderungen:**

1. Prompt-Snapshot pro Step optional persistieren:
   - `trace_run.inputs` oder separates `trace_payload` mit Retention.
   - Standard: aus (nur Hash/Metadaten).
2. Provider-Adapter meldet den exakten Request-Body an den Trace-Kontext.
3. LLM-Trace erhält `step/run_id`, Modell, Finish, Usage.
4. LangChain4j-`ChatModelListener` oder Adapter-Wrapper für Request/Response.
5. Redaction vor Persistenz/Export:
   - API-Keys, Bearer-Token, Passwörter
   - konfigurierbare Regexe/PII-Regeln
6. Sampling:
   - global prozentual
   - per Session/Agent/Workflow überschreibbar
   - HITL-/Fehler-Runs bevorzugt behalten

**Tests:**

- Prompt-Snapshot ist dem richtigen Step zugeordnet.
- Standardkonfiguration speichert keinen Rohprompt.
- Redaction entfernt Secret-Muster.
- Sampling respektiert Overrides.

**Akzeptanz:** Trace zeigt optional den exakten Prompt; ohne Opt-in bleibt
der Prompt aus der DB/Export-Payload heraus.

### LT-05 – Feedback, Datasets und Evaluation (optional)

**Ziel:** LangSmith-nahe Qualitätsschleife, zunächst lokal.

**Änderungen:**

1. Feedback-API/-UI an `trace_run`.
2. Export eines Runs als Dataset-Beispiel:
   - Inputs
   - Outputs
   - Referenz-/Feedback-Metadaten
3. Dataset-/Experiment-Tabellen oder Export nach LangSmith.
4. Online-Evaluatoren optional:
   - Code-Checks (JSON-Schema, Pflichtfelder, Tool-Erfolg)
   - LLM-as-Judge
5. Annotation Queue für HITL-Reviews.

**Tests:**

- Feedback wird korrekt am Run gespeichert.
- Dataset-Export enthält nur erlaubte/maskierte Felder.
- Evaluator-Scores sind reproduzierbar.

**Akzeptanz:** Ein fehlerhafter Produktions-Run kann als Testfall gesichert
und gegen eine neue Version verglichen werden.

## Sicherheit, Datenschutz und Retention

- **Least Privilege:** Trace-API und UI unterliegen Owner-/Admin-Checks;
  globale Traces nur Admin.
- **Masking:** Rohprompts, Tool-Outputs und Credentials sind sensibel.
  Standardmäßig keine Prompt-Bodies in DB/Export.
- **Redaction:** Collector- oder SDK-seitig, vor LangSmith.
- **Retention:**
  - `trace_run` mindestens Session-Retention (Default 7 Tage)
  - konfigurierbare Trace-Retention
  - Datasets separat und länger
  - LLM-Rohlog bleibt 40 MiB Rotation
- **Multi-Tenant:** `owner_id`, `project_id` in Metadata/Tags; Export pro
  Workspace/Environment trennen.
- **Keine Secrets in Logs:** API-Keys, Tokens, Authorization-Header maskieren.
- **LangSmith-Selfhost:** nur bei Bedarf; zusätzliche Infrastruktur und
  Betriebsverantwortung.

## Test- und Gate-Strategie

- Unit-Tests für ID-Fabrik, Projektion, Mapping, Redaction, Sampling.
- Repository-/DB-Tests für `trace_run`-Upsert, Idempotenz, Retention.
- HTTP-Tests für Trace-API, RBAC, unbekannte IDs.
- Quarkus-/OTel-Tests mit In-Memory-Exporter.
- Workflow-Tests für Run → Node → Subworkflow → Agent-Step.
- HITL-/Resume-Tests für Paused/Resumed-Spans.
- Regression: bestehende Event-, Message- und LLM-Trace-Tests bleiben grün.
- Gates: `mvn test`, `./scripts/ci.sh`, `node docs/tools/check-docs.mjs`,
  Testinventar bei neuen Tests.

## Risiken und offene Fragen

1. **Prompt-Volumen:** Exakte Prompts können groß und sensibel sein. Opt-in,
   Redaction und Retention sind Pflicht.
2. **Cross-Session-Hierarchie:** Subworkflows/Subagents laufen in Child-Sessions;
   Parent-Verknüpfung muss über `parentRunId`/`childSessionId` stabil sein.
3. **Virtual Threads:** OTel-Context wird nicht automatisch über alle
   Thread-Grenzen propagiert; explizite Context-Übergabe nötig.
4. **Event-Retention:** 7 Tage reichen für Debugging, nicht für Langzeit-Datasets.
5. **DB-Wachstum:** `trace_run`/Payloads brauchen Retention und Indizes.
6. **LangSmith-Ausfall:** Export darf den Agenten nicht blockieren; Collector
   puffert, QOC schreibt lokal weiter.
7. **Provider-Parität:** HTTP- und LangChain4j-Pfad müssen dieselben Trace-Daten
   liefern.
8. **Keine Metrics/Logs in LangSmith:** Metriken/Logs bleiben in
   Prometheus/Grafana/Loki; LangSmith ist die Trace-/Eval-Senke.

## Empfohlene Reihenfolge

1. **LT-01** – Korrelation und IDs (klein, hoher Nutzen)
2. **LT-02** – lokale Trace-Projektion + API/UI (unabhängig von LangSmith)
3. **LT-03** – OTel-Spans + Collector/LangSmith-Export
4. **LT-04** – Prompt-Capture, LLM-Trace, Redaction/Sampling
5. **LT-05** – Feedback/Datasets/Evaluation (optional)

Der erste sinnvolle Implementierungsschnitt ist LT-01 + LT-02: Damit werden
die bereits vorhandenen Event-Daten ohne externe Abhängigkeit als Trace
nutzbar, und jede spätere LangSmith-Anbindung erhält stabile IDs und
maskierbare Payloads.
