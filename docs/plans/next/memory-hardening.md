# Plan: Memory-Hardening und Addon-Grenze

> **Status:** In Progress (2026-12-06) – Addon, Engine, Config, Wiring, Audit, Import/Extraktion, Operator-API und UI umgesetzt; optionale Hybrid-Suche und vollständige GDPR-Blob-Purge offen
> **Scope:** `engine-addon-memory`, `engine`, `quarkus`, Docs
> **Ziel:** Den vorhandenen faktbasierten Memory von einem globalen,
> lexikalischen Cache zu einem **gescopten, temporal korrekten und auditierbaren**
> Gedächtnis ausbauen – mit einer klaren Trennung zwischen dem, was
> ausschließlich im Addon möglich ist, und dem, was zwingend Engine-Änderungen
> braucht.
>
> **Verwandte Dokumente:**
> [`../done/ext-03-semantic-memory.md`](../done/ext-03-semantic-memory.md),
> [`qoc-engineering-hardening.md`](qoc-engineering-hardening.md)

---

## 1. Zielbild

Memory soll künftig:

- **pro Scope isoliert** sein (Mandant/Projekt/User),
- **retirierte Fakten standardmäßig ausschließen**,
- **nachvollziehbar** schreiben und retirieren (Reason, Supersedes, Actor),
- **relevanter retrieven** (BM25 + Graph + Recency/Confidence, keine
  Substring-Zufallstreffer),
- **nicht unbegrenzt wachsen** (`max-facts`, `max-tier`),
- über **API/UI** kuratiert, exportiert und gelöscht werden können,
- und im Prompt nur dann erscheinen, wenn Memory wirklich aktiviert und
  erlaubt ist.

Der Plan trennt bewusst:

1. **Addon-only** – sofort umsetzbar, ohne `engine` oder `quarkus` zu ändern.
2. **Engine/Quarkus** – notwendig für globale Invarianten, Kontext-Injection,
   Persistenz, API und GDPR.

---

## 2. Nicht-Ziele

- Kein Vektorstore in dieser Phase.
- Keine autonome Extraktion im Haupt-Turn.
- Keine freie Keyword-Generierung pro Modellantwort als Memory-Ersatz.
- Kein UI-Redesign.
- Kein neuer Provider.
- Keine mehrstufige Multi-Instance-Synchronisation in Phase 1.
- Keine Änderung der Event-Sourcing-Semantik des Session-Journals.

---

## 3. Ausgangslage

| Bereich | Aktueller Stand | Beleg |
|---|---|---|
| Aktivierung | `engine.memory.enabled=false` per Default; Backend `auto/memory/sql` | `quarkus/src/main/resources/application.properties` |
| Modell | faktbasiert: `entity`, `relation`, `value`, `validFrom`, `validTo`, `provenance`, `confidence`, `tier` | `engine/src/main/java/de/augmentia/oc/engine/core/model/Fact.java` |
| Port | `MemoryStore` mit `upsert`, `retire`, `query`, `asOf`, `diff`, `checkAnswerable` | `engine/src/main/java/de/augmentia/oc/engine/core/port/store/MemoryStore.java` |
| Adapter | In-Memory, SQLite, PostgreSQL | `adapter/memory`, `adapter/sql`, `adapter/sqlite` |
| Schreiben | `memory_write`-Tool | `engine-addon-memory/.../MemoryWriteTool.java` |
| Lesen | `memory_query`-Tool | `engine-addon-memory/.../MemoryQueryTool.java` |
| Prompt-Injection | `ContextBuilder` injiziert Memory-Block, Modi `none/relevant/recent` | `engine/src/main/java/de/augmentia/oc/engine/runtime/context/ContextBuilder.java` |
| Retrieval | BM25-ähnlich, Kommentar verspricht Graph-Traversierung | `engine/src/main/java/de/augmentia/oc/engine/runtime/memory/RetrievalService.java` |
| Preflight | `isMemoryAnswerable()` vorhanden, aber nicht aufgerufen | `ContextBuilder.java` |
| API/UI | keine Memory-REST-API, keine UI | – |
| Import/Extraktion | Doku nennt `MemoryImporter`/`ExtractionService` implementiert; im aktuellen Working Tree nicht vorhanden | `docs/plans/done/ext-03-semantic-memory.md`, `docs/meta/STATUS.md` |

### 3.1 Aktueller Ablauf

```text
memory_write ──► MemoryStore.upsert ──► InMemory/SQLite/Postgres
                                            │
memory_query ──► RetrievalService.retrieve ┘
                        │
ContextBuilder.prepare ─┴─► Memory-Block im System-Prompt
```

Wichtig: **Prompt-Injection und Tools laufen über denselben Store, aber über
zwei verschiedene Retrieval-Pfade.** Das Addon kontrolliert nur den Tool-Pfad.
Der ContextBuilder nutzt den Engine-eigenen `RetrievalService`.

---

## 4. Befunde

### P0 – Sicherheit und Korrektheit

| Befund | Wirkung | Beleg |
|---|---|---|
| Kein Scope in `Fact`/`MemoryQuery` | Memory ist global pro Prozess; Cross-User-/Cross-Projekt-Leak bei aktiviertem Memory | `Fact.java`, `MemoryQuery.java`, `InMemoryMemoryStore.java`, `AbstractJdbcMemoryStore.java` |
| Retirierte Fakten werden ohne `asOf` mitgeliefert | veraltete/widersprüchliche Fakten im Prompt und in Tool-Ergebnissen | `InMemoryMemoryStore.query`, `AbstractJdbcMemoryStore.query` |
| `max-facts`, `max-tier`, `retrieval` werden nicht gelesen | keine Begrenzung, keine Tier-Policy, keine Retrieval-Auswahl | `application.properties`; kein Fund im Java-Code |

### P1 – Qualität und Wartbarkeit

| Befund | Wirkung | Beleg |
|---|---|---|
| „BM25 + Graph“ ist nur BM25 | Graph-Expansion fehlt; Kommentar ist irreführend | `RetrievalService.java` |
| Substring-Matching | `java` matcht `javascript`; keine Normalisierung | `RetrievalService.countOccurrences` |
| Filter nach Top-k | `memory_query` filtert `entity`/`relation` erst nach dem Retrieval | `MemoryQueryTool.java` |
| SQL-Kandidatenlimit | nur die neuesten `candidateLimit` Fakten werden bewertet | `AbstractJdbcMemoryStore.query` |
| Konfliktregel zu aggressiv | gleiche `entity`/`relation`, anderer `value` → automatisches Retire; mehrwertige Fakten brechen | `InMemoryMemoryStore.upsert`, `AbstractJdbcMemoryStore.upsert` |
| `retire` ignoriert `reason`/`supersededBy` | kein Audit, kein Rollback trotz Doku | beide Adapter |
| `MemoryDiff.changed` immer leer; `RetiredFact` ungenutzt | Doku und Modell passen nicht zusammen | `MemoryDiff.java`, `RetiredFact.java` |
| In-Memory-`asOf` nimmt `findFirst()` | nicht deterministisch bei mehreren gültigen Versionen | `InMemoryMemoryStore.asOf` |
| Workflow-ContextBuilder setzt immer `NoOpMemoryStore` | Memory-Hinweis kann ohne aktives Memory im Prompt landen | `Engine`-Workflow-ContextFactory |

### P2 – Betrieb und Features

| Befund | Wirkung |
|---|---|
| Keine REST-API/UI für Fakten | kuratierte Memory-Pflege nur über Agent-Tools |
| Kein GDPR-Export/Delete | `retire` ist kein Delete; personenbezogene Daten bleiben |
| Keine gemeinsamen Contract-Tests | In-Memory/SQLite/Postgres können semantisch driften |
| `lower(entity)`/`lower(relation)` vs. normale Indizes | Indexnutzung fraglich; Textsuche ohne FTS |
| Version/Cache prozesslokal | Multi-Instance-Cache sieht fremde Writes nicht |
| `MemoryImporter`/`ExtractionService` fehlen | Doku behauptet Implementierung; QP-14-Fall |

---

## 5. Architekturgrenze

`engine-addon-memory` hängt von `engine` ab, aber **nicht** von `quarkus`.
Die Engine darf laut ArchUnit **nicht** von Addons abhängen
(`qocEngineDoesNotDependOnAddons`). Daraus folgt:

- Das Addon darf öffentliche Engine-Typen nutzen.
- Das Addon darf keine Core-Interfaces, Models oder Adapter ändern.
- Das Addon darf keine Quarkus-REST-Ressourcen oder CDI-Beans hinzufügen.
- Das Addon kann Tool-Verhalten verbessern, aber **nicht** die
  ContextBuilder-Injection oder die Store-Semantik.

### 5.1 Addon-only vs. Engine/Quarkus

| Concern | Nur im Addon? | Begründung |
|---|---|---|
| Tool-Eingabe validieren/normalisieren | **Ja** | `MemoryWriteTool`/`MemoryQueryTool` sind im Addon |
| Provenienz als Liste, Confidence/Tier im Tool | **Ja** | Tool-Schema und `Fact`-Konstruktion im Addon |
| Retirierte Fakten im Tool-Ergebnis filtern | **Ja** | Addon sieht `validTo` und kann clientseitig filtern |
| Besseres BM25/Graph im Tool-Retrieval | **Ja** | Addon kann eigenen Retriever über `MemoryStore.query` bauen |
| Deterministische Tool-Ausgabe | **Ja** | Addon sortiert und formatiert |
| Prompt-Injection korrigieren | **Nein** | `ContextBuilder` liegt in `engine` |
| Scope/Isolation | **Nein** | `Fact`, `MemoryQuery`, Schema und alle Adapter betroffen |
| Globale Retired-Filterung | **Nein** | Store-/Query-Semantik in `engine` |
| `max-facts`/`max-tier` global | **Nein** | Config und Store-Lifecycle in `engine`/`quarkus` |
| Audit/Reason/Supersedes | **Nein** | Persistenz und Adapter in `engine` |
| REST/UI/GDPR | **Nein** | `quarkus` und Engine-Ports |
| Metriken | **Nein** | `MetricsPort`/Wiring in Engine/Quarkus |

**Konsequenz:** Addon-only verbessert die **Tool-Qualität**, aber nicht die
globale Memory-Sicherheit. Wer nur das Addon ändert, behebt weder Cross-User-
Leaks noch falsche Prompt-Injection.

---

## 6. Was ausschließlich in `engine-addon-memory` implementierbar ist

### MH-A1 – `MemoryToolSupport`

Neue Addon-Klasse für gemeinsame Tool-Logik:

- Trimmen und Validieren von `entity`, `relation`, `value`.
- Leere Werte ablehnen; maximale Längen definieren.
- `provenance` als **String oder String-Array** akzeptieren und zu
  `List<String>` normalisieren.
- `confidence` optional (Default `1.0`, Bereich `0..1`).
- `tier` optional (Default `0`, `>= 0`).
- Deterministische Fact-ID mit **UTF-8** und normalisierten Bestandteilen.
- Exakte Idempotenzprüfung vor dem Schreiben (derselbe Fakt → gleiche ID,
  keine doppelte Meldung).
- Keine stillen `null`-Werte; typisierte `IllegalArgumentException`.

**Nicht möglich:** globale Konfliktauflösung, Hard-Delete, Scope.

### MH-A2 – `MemoryRetrievalService` im Addon

Neuer, tool-lokaler Retriever:

- Kandidaten über `MemoryStore.query` mit ausreichendem Limit laden.
- Retirierte Fakten standardmäßig ausschließen (`validTo <= now`).
- Echte Tokenisierung (`\W+`, Lowercase, Mindestlänge), kein Substring.
- BM25 mit Term Frequency, Document Frequency und Längennormalisierung.
- Graph-Expansion über gemeinsame `entity`/`relation`-Nachbarn.
- Score-Boost für `confidence`, `tier`, Aktualität.
- Deterministische Sortierung: Score, dann `eventTime`, dann `factId`.
- Optional `includeRetired`, `asOf`.

**Grenze:** Der Retriever sieht nur, was `MemoryStore.query` liefert. Ohne
Pagination/Count im Port ist die Kandidatenmenge begrenzt.

### MH-A3 – `MemoryQueryTool` verbessern

- `entity`/`relation` **vor** dem Retrieval filtern, nicht danach.
- `includeRetired` optional (Default `false`).
- `text`-Suche über den Addon-Retriever.
- Ausgabe mit `factId`, `entity`, `relation`, `value`, `validFrom`,
  `validTo`, `confidence`, `tier`, `provenance`.
- Klare Meldung bei leerem Ergebnis.
- Token-Budget für die Ausgabe (z. B. max. 4.000 Zeichen) und `limit`
  begrenzen.
- Permission-Gate unverändert aufrufen.

### MH-A4 – `MemoryWriteTool` verbessern

- Schema erweitern: `provenance` array/string, `confidence`, `tier`.
- Validierung über `MemoryToolSupport`.
- `eventTime` und `validFrom` konsistent setzen.
- Exakte Duplikate idempotent behandeln.
- Optional: Warnung bei aktivem Konflikt (gleiche `entity`/`relation`,
  anderer `value`), aber **keine** stille Änderung der Store-Semantik.
- Permission-Gate unverändert aufrufen.

### MH-A5 – Addon-Tests

- `MemoryToolSupportTest`: Normalisierung, Provenienz, Confidence/Tier,
  UTF-8-ID, ungültige Eingaben.
- `MemoryRetrievalServiceTest`: BM25, Graph-Boost, retired Filter,
  Recency/Confidence, deterministische Reihenfolge.
- `MemoryToolsTest` erweitern: Array-Provenienz, `includeRetired`,
  Filter vor Top-k, Idempotenz, Permission-Gate.
- `engine-addon-memory` muss ohne Quarkus und ohne Engine-Änderung bauen.

### MH-A6 – Native Reflection

`reflect-config.json` prüfen. Neue Hilfsklassen werden direkt aufgerufen und
brauchen normalerweise keinen Reflection-Eintrag; die beiden Tool-Klassen
bleiben reflektiv erreichbar.

### Akzeptanz Addon-only

- `mvn -q -pl engine-addon-memory test` grün.
- Keine Änderungen an `engine/` oder `quarkus/`.
- Tool-Schema rückwärtskompatibel (neue Felder optional).
- Retirierte Fakten erscheinen nicht mehr in `memory_query`-Ergebnissen.
- Bessere Retrieval-Qualität nur für Tools, nicht für den Prompt.

---

## 7. Zwingende Engine-Änderungen

### E1 – Scope-Modell

**Warum:** Ohne Scope bleibt Memory global und ist im Multi-User-Betrieb ein
Datenleck.

**Änderungen:**

- Neues `MemoryScope` (z. B. `tenant`, `project`, `user`), Default `global`.
- `Fact` um `scope` erweitern; alter Konstruktor bleibt als Overload.
- `MemoryQuery` um `scope` und `includeRetired` erweitern.
- `MemoryStore`-Semantik: jede Query/jeder Write ist scoped.
- Migration `V17__memory_scope.sql` für PostgreSQL und SQLite.
- Indizes auf `(scope, entity, relation)` und `(scope, valid_to)`.
- Tools und ContextBuilder übergeben den Session-/Projekt-Scope.

**Akzeptanz:** Zwei User/Projekte sehen jeweils nur ihre Fakten; Isolationstest
für In-Memory und SQLite.

### E2 – Temporale Query-Semantik

**Warum:** Retirierte Fakten dürfen nicht Standard sein.

**Änderungen:**

- `MemoryQuery.includeRetired` (Default `false`).
- Beide Adapter filtern standardmäßig `valid_to is null or valid_to > now`.
- `asOf` bleibt explizit historisch.
- `InMemoryMemoryStore.asOf` sortiert nach `validFrom desc` (deterministisch).
- `RetrievalService` und `ContextBuilder` nutzen die neue Semantik.

**Akzeptanz:** Retired-Fakt ist in normaler Query unsichtbar, mit
`includeRetired=true` sichtbar; `asOf` liefert die richtige Version.

### E3 – Store-Lifecycle und Audit

**Warum:** `retire` ist heute nur ein `valid_to`-Update ohne Begründung.

**Änderungen:**

- `retire` persistiert `reason` und `supersededBy` (Spalten oder
  `memory_retirement`-Tabelle).
- `MemoryDiff.changed` implementieren oder aus dem Modell entfernen.
- `RetiredFact` verdrahten oder entfernen.
- `count`, `delete`/`purge` und optional `list` für API/GDPR.
- Konfliktregel konfigurierbar machen (Kardinalität, gleiche Relation,
  Confidence).

**Akzeptanz:** Audit-Record für jede Retirement; `diff` zeigt Änderungen;
Delete ist nachweisbar.

### E4 – Konfiguration

**Warum:** `max-facts`, `max-tier`, `retrieval` sind heute tote Keys.

**Änderungen:**

- `max-facts` im Store durchsetzen (Retire/Eviction-Policy oder Write-Ablehnung).
- `max-tier` im Write-Pfad prüfen.
- `retrieval` (`top-k`/`all`/`none`) im ContextBuilder berücksichtigen.
- Oder die Keys entfernen, wenn sie nicht gewollt sind (QP-14).

**Akzeptanz:** Jeder konfigurierte Key hat einen Test und eine sichtbare
Wirkung; keine tote Config.

### E5 – Retrieval-SPI oder Engine-Retrieval

**Warum:** Das Addon darf nicht von der Engine aufgerufen werden
(ArchUnit). Der ContextBuilder braucht aber bessere Retrieval-Qualität.

**Optionen:**

1. `RetrievalService` in `engine` verbessern (einfach, aber Duplikat zum Addon).
2. Engine-Port `MemoryRetriever` definieren; Quarkus verdrahtet die
   Addon-Implementierung.
3. Addon-Retriever in `engine` verschieben, wenn er core-tauglich ist.

**Empfehlung:** Option 2, wenn Addon und Engine dieselbe Qualität nutzen
sollen; sonst Option 1 für Phase 1.

**Akzeptanz:** `ContextBuilder` und `memory_query` liefern dieselbe
Relevanzlogik oder klar dokumentierte Unterschiede.

### E6 – Engine-/Quarkus-Wiring

**Warum:** NoOp-Memory und Tool-Gating sind heute inkonsistent.

**Änderungen:**

- Workflow-ContextBuilder darf `NoOpMemoryStore` nicht als aktives Memory
  behandeln.
- Memory-Hinweis nur einfügen, wenn Store aktiv **und** Tool verfügbar.
- Agent-Level-Gating für `memory_query`/`memory_write` (read/write getrennt).
- Memory-Metriken (Hits, Injection-Tokens, Retires, Konflikte).
- `memoryStore()`/`ExtensionPorts` sauber zwischen `null`, NoOp und aktiv
  unterscheiden.

**Akzeptanz:** Kein Memory-Hinweis ohne Memory; Read-only-Agent kann nicht
schreiben; Metriken sichtbar.

### E7 – API, Import, Extraktion, GDPR

**Warum:** Kuratierung und Löschung sind heute nicht möglich.

**Änderungen:**

- REST: `GET/POST/DELETE /api/memory/facts`, Suche/Export.
- Optional UI.
- `MemoryImporter`/`ExtractionService` entweder implementieren oder aus Doku
  und Status entfernen.
- GDPR-Export/Delete für Fakten und Provenienz.
- Tombstone- vs. Hard-Delete-Entscheidung dokumentieren.

**Akzeptanz:** Fakt kann ohne DB-Eingriff angelegt, exportiert und gelöscht
werden; Doku beschreibt, was bleibt.

### E8 – Docs Truth

- `docs/meta/STATUS.md` und `docs/plans/done/ext-03-semantic-memory.md`
  korrigieren.
- „implementiert“ nur mit erreichbarem Aufrufpfad.
- Addon-only- und Engine-Änderungen getrennt dokumentieren.

---

## 8. Arbeitspakete und Reihenfolge

| ID | Paket | Prio | Aufwand | Abhängig von | Ergebnis |
|---|---|---|---|---|---|
| MH-00 | Docs Truth und Bestandsaufnahme | P0 | 0,5 PD | – | Doku entspricht Code |
| MH-01 | Addon-only Tool-Hardening | P0 | 2–3 PD | – | bessere Tools, retired Filter, Tests |
| MH-02 | Engine Scope + Temporal + Config | P0 | 4–6 PD | MH-00 | Isolation, korrekte Queries, Config wirksam |
| MH-03 | Engine-/Quarkus-Wiring | P1 | 2–3 PD | MH-02 | Prompt-Injection und Gating korrekt |
| MH-04 | Retrieval/Consolidation | P1 | 4–6 PD | MH-01, MH-02 | echte BM25/Graph, Audit, Konfliktregeln |
| MH-05 | API/Import/GDPR | P2 | 5–8 PD | MH-02, MH-03 | kuratierbar, exportierbar, löschbar |
| MH-06 | Optional Hybrid/Keywords | P3 | 3–5 PD | MH-04 | Tags/FTS/Embeddings nur bei Bedarf |

**Empfohlene Reihenfolge:**

1. **MH-00** – Doku korrigieren, damit keine falschen Versprechen bleiben.
2. **MH-01** – Addon-only sofort liefern; kein Engine-Risiko.
3. **MH-02** – Scope und Temporalität; ohne das ist Memory nicht
   mandantenfähig.
4. **MH-03** – Wiring; ohne das wirken die Core-Fixes nicht im Prompt.
5. **MH-04** – Retrieval und Konsolidierung.
6. **MH-05** – Betrieb, API, GDPR.
7. **MH-06** – nur nach Messung (E8), nicht vorher.

---

## 9. Testplan

### Addon

- `MemoryToolSupportTest`
- `MemoryRetrievalServiceTest`
- erweiterte `MemoryToolsTest`
- `mvn -q -pl engine-addon-memory test`

### Engine

- `MemoryStoreContract` für In-Memory, SQLite, PostgreSQL.
- Scope-Isolation: User A sieht User B nicht.
- Temporalität: retired standardmäßig unsichtbar, `asOf` historisch korrekt.
- Config: `max-facts`, `max-tier`, `retrieval` wirksam.
- Konflikt/Audit: Reason/Supersedes persistiert.
- `ContextBuilder`-Test: kein Memory-Block bei NoOp/ohne Permission.
- Tool-Gating: Read-only-Agent kann nicht schreiben.

### Integration

- `memory_write` → ContextBuilder → Prompt enthält nur erlaubte/scoped Fakten.
- Retired Fakt erscheint nicht im Prompt.
- Zwei Sessions/Projekte parallel ohne Überkreuzung.
- API/Export/Delete-Roundtrip.

### Gates

- `mvn test` im betroffenen Modul.
- `node docs/tools/check-docs.mjs`.
- `./scripts/count-tests.sh --check`.
- Bei Engine-Änderungen: `mvn -q -pl engine verify` (JaCoCo ≥ 80 %).

---

## 10. JSON-Struktur für Memory-Logs

Für Audit und Replay: **Event-Log append-only**, Fakten als Projektion.

```json
{
  "v": 1,
  "ts": "2026-12-06T10:15:00Z",
  "op": "UPSERT",
  "actor": "agent:qoc",
  "fact": {
    "id": "fact_01JABCDEF",
    "scope": "project:qoc",
    "entity": "Quarkus",
    "relation": "version",
    "value": "3.40",
    "validFrom": "2026-12-06T10:15:00Z",
    "validTo": null,
    "confidence": 1.0,
    "tier": 0,
    "provenance": ["file:pom.xml#L21"],
    "tags": ["build", "java"]
  },
  "reason": "observed in pom.xml",
  "supersedes": null
}
```

Regeln:

- `scope` ist Pflicht.
- `tags` sind kontrolliertes Vokabular.
- `keywords` nur optional und normalisiert, max. 3–5, für Exact-Match.
- Keine freie Keyword-Wolke pro Modellantwort.
- Kein Roh-Convo-Log als Memory; nur Fakten/Episoden mit Provenienz.
- `op`: `UPSERT`, `RETIRE`, `CONFIRM`, `MERGE`.
- `reason`/`supersedes` sind Audit, keine Modellprosa.

---

## 11. Risiken und offene Entscheidungen

| Risiko/Entscheidung | Auswirkung | Vorschlag |
|---|---|---|
| Scope-Granularität | Tenant vs. Projekt vs. User | Mit `MemoryScope` mehrdimensional beginnen; Default `global` nur für Migration |
| Konfliktregel | mehrwertige Fakten vs. Retire | Relation-Kardinalität explizit machen; nicht pauschal retiren |
| Delete vs. Retire | GDPR vs. Audit | Retire für Historie, separater Purge/Tombstone für GDPR |
| Addon-Retriever vs. Engine-Retriever | Duplikat oder SPI | Engine-Port `MemoryRetriever` bevorzugen, wenn ContextBuilder profitiert |
| Keywords | Rauschen/Drift | Nur als Tags/Aliase, asynchron und kontrolliert |
| Multi-Instance | Cache/Version | Version aus DB oder Cache pro Request; später |
| Doku | falsche „implementiert“-Aussagen | MH-00 vor allen weiteren Schritten |

---

## 12. Umsetzungsstand (2026-12-06)

| Paket | Status | Beleg |
|---|---|---|
| MH-00 Docs Truth | **done** | `STATUS.md`, `ext-03` und Build-/Runtime-Gate-Doku bereinigt |
| MH-01 Addon-only Tool-Hardening | **done** | `MemoryToolSupport`, `MemoryRetrievalService`, erweiterte `MemoryWriteTool`/`MemoryQueryTool`; Addon-Tests grün |
| MH-02 Engine Scope/Temporal/Config | **done** | Scope, Storage-ID, Migrationen, Default-Retired-Filter, deterministisches `asOf`, `max-facts`/`max-tier`/`retrieval` und Engine-Wiring umgesetzt |
| MH-03 Engine-/Quarkus-Wiring | **done (Basis)** | Scope aus Workspace/Owner in Prompt, ToolContext und Memory-API; NoOp-Hinweis entfernt; Read-/Write-Trennung bleibt offen |
| MH-04 Retrieval/Consolidation | **done (Basis)** | Engine-/Addon-Retrieval mit Graph/Recency, Retirement-Audit, Konsolidierung, DB-Version und `MemoryDiff.changed` über Fact-History; komplexe automatische Regeln offen |
| MH-05 API/Import/GDPR | **done (Basis)** | REST-API, Export, Delete, Purge, Import, Markdown-Importer, Tier-0/opt-in-LLM-Extraktion, Retirement-Audit, Memory-UI und `MemoryPurgeHook` für Host-Artefakte umgesetzt |
| MH-06 Hybrid/Keywords | **partial** | Tags an Facts, Tools, API, UI und Engine-Prompt; BM25 + Feature-Hashing-Vektor mit RRF. Externe neuronale Embeddings offen |

**Addon-only umgesetzt:**

- Eingabevalidierung, Trimmen und Längenlimits.
- `provenance` als String oder String-Array.
- `confidence` und `tier` im Write-Tool.
- Deterministische UTF-8-Fact-ID (altes UUID-v3-Schema bleibt kompatibel).
- Tool-lokales BM25 mit echter Tokenisierung, Graph-Boost und Recency/Confidence.
- Retirierte Fakten standardmäßig im `memory_query` ausgeblendet;
  `includeRetired=true` für Historie.
- Filter `entity`/`relation` vor dem Top-k.
- Kompakte Ausgabe mit Fact-ID, Gültigkeit, Confidence, Tier und Provenienz.
- Tests für Support, Retrieval, Tools und Permission-Gate.
- `engine-addon-memory`: 20 Tests, `mvn -q -pl engine-addon-memory verify` grün.
- Quarkus: `MemoryResourceTest` deckt Create/List/Export/Delete/Import ab.

**Engine umgesetzt (MH-02, Scope/Temporal):**

- `MemoryScope(tenant, project, owner)` mit stabilem Storage-Key.
- `Fact` und `MemoryQuery` tragen einen Scope; alte Konstruktoren bleiben
  kompatibel und verwenden den globalen Scope.
- `MemoryQuery.includeRetired` mit Default `false`.
- In-Memory- und JDBC-Adapter filtern Scope und standardmäßig retirierte Fakten.
- `storage_id` trennt gleiche Fact-IDs in verschiedenen Scopes.
- Migrationen `V17__memory_scope.sql` für PostgreSQL und SQLite.
- Deterministisches `asOf` im In-Memory-Adapter.
- `ContextBuilder` kann einen Scope setzen, nutzt ihn im Cache-Key und im
  Engine-`RetrievalService`.
- `max-facts`/`max-tier` werden über `BoundedMemoryStore` im Engine-Pfad
  durchgesetzt; `retrieval` steuert `top-k`/`all`/`none` im ContextBuilder.
- `ToolContext` trägt den Scope; `QocEngine`, `Step` und `UndoRuntime` geben
  ihn weiter.
- Tool- und Prompt-Scope werden aus Workspace + Owner abgeleitet.
- Operator-API, Export, Delete und Import sind vorhanden.
- Engine-`RetrievalService` nutzt jetzt echte Tokenisierung, Graph-Boost,
  Recency/Confidence/Tier wie das Addon.
- `MemoryConsolidator` entfernt Duplikate und auditiert die Retirement-Gründe.
- SQL-`version()` kommt aus `memory_version` (Migration V19); damit sehen
  mehrere Instanzen Änderungen derselben DB.
- `Fact.tags` (Migration V20), Tag-Input in Tools/API/UI; BM25 indexiert Tags.
- LLM-Extraktion Tier 1 ist über `POST /api/memory/extract` mit `tier>=1`
  opt-in (vorausgesetzt `max-tier` erlaubt sie).
- UI kann Markdown importieren, Tier 0/1 extrahieren und konsolidieren.
- `engine.memory.inject-tags` filtert den Prompt-Memory-Block nach Tags.
- `MetricsMemoryStore` zählt Upserts, Retires, Queries, Deletes, Purges.
- `purgeRetirementsBefore` und `DELETE /api/memory/retirements` begrenzen die
  Audit-Historie.
- Importe und Extraktionen konsolidieren Duplikate automatisch.
- `MemoryEmbedding` (Feature Hashing, 256 Dimensionen) ergänzt BM25 in
  Engine- und Addon-Retrieval um ein Cosine-Signal; BM25- und Vektor-Ränge
  werden per Reciprocal Rank Fusion kombiniert.
- `MemoryDiff.changed` liest frühere Fact-Versionen aus
  `memory_fact_change` (Migration V21).
- `MemoryPurgeHook` erlaubt Hosts, verknüpfte Blobs/Caches/Provenienz beim
  Scope-Purge mitzulöschen.
- `MetricsMemoryStore` zählt Memory-Operationen.
- Optionale Hintergrund-Konsolidierung über
  `engine.memory.consolidate-interval-seconds`; Audit-Retention über
  `engine.memory.retirement-retention-days`.
- Engine-Coverage: **81,24 %**; `mvn -q -pl engine verify` grün.

**Engine-/Quarkus-Wiring (MH-03):**

- `MemoryScope.workspace(...)` leitet einen stabilen Projekt-Scope aus dem
  Workspace-Pfad ab; zufällige Session-`ProjectId` wird nicht mehr verwendet.
- `ContextBuilder` leitet den Scope automatisch aus Session-Workspace und
  Owner ab, wenn kein expliziter Scope gesetzt wurde.
- `ToolContext` trägt den Scope; `QocEngine` setzt ihn aus `SessionInfo`.
- `memory_write`/`memory_query` verwenden den ToolContext-Scope.
- Workflow-Kontexte erhalten keinen Memory-Hinweis mehr, wenn der Store nur
  ein `NoOpMemoryStore` ist.
- `MemoryPortContributor` und `MemoryToolContributor` sind runtime-gated,
  nicht mehr build-time-gated.
- `max-facts`, `max-tier` und `retrieval` werden im Engine-Pfad verwendet.

**Operator-API (MH-05):**

- `GET /api/memory/facts`
- `POST /api/memory/facts`
- `POST /api/memory/facts/{id}/retire`
- `DELETE /api/memory/facts/{id}`
- `DELETE /api/memory/facts?confirm=true` (Scope-Purge)
- `GET /api/memory/retirements`
- `GET /api/memory/export`
- `POST /api/memory/import`
- `POST /api/memory/import-markdown`
- `POST /api/memory/extract`
- `POST /api/memory/consolidate`
- React-Seite `/memory` mit Liste, Filter, Anlegen, Retire, Delete, Export, Audit, Import/Extract und Consolidate.

**UI und Import:**

- React-Seite `/memory` mit Filter, Anlegen, Retire, Delete, Export und Audit.
- `reactflow/shared/api.ts` enthält die Memory-API-Methoden.
- Markdown-Importer (`- entity: relation = value`) und tier-0-Extraktion.
- Scope-Purge über `DELETE /api/memory/facts?confirm=true`.

**Bewusste Grenze:** Externe neuronale Embeddings bleiben offen. Für
Host-Artefakte (Blobs/Caches/Provenienz) existiert der `MemoryPurgeHook`;
konkrete Host-Implementierungen sind deploymentspezifisch. Die
Hintergrund-Konsolidierung ist opt-in über
`engine.memory.consolidate-interval-seconds` (Default 0); Importe/Extraktionen
konsolidieren sofort.

## 13. Definition of Done

- Addon-only-Paket ist ohne Engine-/Quarkus-Änderung grün.
- Retirierte Fakten erscheinen nicht mehr in `memory_query`.
- Scope-Isolation ist getestet.
- `max-facts`/`max-tier`/`retrieval` sind wirksam oder entfernt.
- ContextBuilder injiziert nur aktive, erlaubte, gescopte Fakten.
- Audit/Retire ist nachvollziehbar.
- API/Export/Delete oder eine dokumentierte Entscheidung dagegen.
- Docs beschreiben exakt den implementierten Stand.
