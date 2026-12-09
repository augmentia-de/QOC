# UI Review – QOC React UI

> **Status:** Review (2026-12-09) – Iterationen 1–3 und Team-UI umgesetzt,
> siehe Sektion 10 (Umsetzungsstand). Offen: Lazy Loading, N+1-Listen,
> Design-Tokens, A11y-Pass.
> **Scope:** `reactflow/` (App unter `/`), Legacy-Chat unter `/core`, Routing,
> CSS, Bedienlogik; optional: Team-Modul (`-Pteam`)
> **Basis:** Statische Code-Prüfung. Kein laufender Server auf 8080/8090/5173;
> keine Screenshot- oder Browser-Prüfung.
> **Related:** [`next/ui-improvements.md`](../../plans/next/ui-improvements.md),
> [`active/frontend-output-limit-and-tool-checkbox.md`](../../plans/next/frontend-output-limit-and-tool-checkbox.md),
> [`active/team-module-integration.md`](../../plans/done/team/team-module-integration.md),
> [`done/mobile-workflow-ui.md`](../../plans/done/mobile-workflow-ui.md),
> [`tests/ui-security-tests.md`](../../plans/next/tests/ui-security-tests.md),
> [`tests/ui-workflow-editor-tests.md`](../../plans/next/tests/ui-workflow-editor-tests.md),
> [`../engineering/workflow.md`](../../architecture/workflow.md)

---

## 1. Kurzfazit

Funktional ist fast alles vorhanden. Die UI hat aber fünf wiederkehrende
Probleme:

1. **Irreführende oder tote Bedienelemente** (Chat-Agent, Theme, Backend-URL,
   Dashboard-Kachel, Legacy-Chat).
2. **Fehlende Informationsarchitektur** (elf flache Navigationseinträge, kein
   aktiver Zustand, verwaiste Seiten).
3. **Kein Designsystem** (Inline-Styles, 80 Hex-Farben, native Dialoge).
4. **Unfertige Mobile-Pfade** (Editor ohne Speichern/Validieren/Run,
   Zwei-Spalten-Layouts, Tabellen).
5. **Fehlende Frische und Rückmeldung** (HITL lädt einmal, Chat scrollt nicht,
   Fehler nur per `alert` oder `console.error`).

Der bestehende `/core`-Chat ist in Teilen weiter als die React-App: Er hat
Auto-Scroll und CSS-Variablen. Bevor neue Features gebaut werden, sollte die
React-App diese Basics übernehmen.

Das Team-Modul (`-Pteam`, optional) ist über den Chat nutzbar, hat aber
weder eine Definitions-UI noch einen sichtbaren Aktivierungszustand; Zielbild
dafür steht in Sektion 3.

---

## 2. Befunde

### P0 – Bugs und Irreführungen

#### UI-01 – Chat: „Interrupt“ sendet statt abzubrechen

- **Befund:** Während `sending` beschriftet `ChatPage.tsx:483` den Button als
  „Interrupt“, der `onClick` ruft aber weiterhin `send()` auf
  (`ChatPage.tsx:315`). Ein Klick kann einen zweiten Prompt starten. Daneben
  existiert ein separater „Cancel“-Button.
- **Wirkung:** Doppelte Turns, verwirrende Bedienung, schwer reproduzierbare
  Kosten.
- **Änderung:** Während `sending` den Send-Button deaktivieren; einen echten
  Stop-Button an `Sessions.interrupt(sessionId)` binden. Kein zweiter
  `send()`-Aufruf aus dem laufenden Zustand.

#### UI-02 – Chat scrollt nicht mit

- **Befund:** In `ChatPage.tsx` gibt es kein `scrollTop`-Handling. Bei
  Streaming-Antworten und neuen Nachrichten bleibt die Ansicht oben stehen.
  Der Legacy-Chat macht das bereits (`reactflow/core/src/main.ts:99`).
- **Wirkung:** Der Nutzer sieht die Antwort erst nach manuellem Scrollen.
- **Änderung:** Auto-Scroll mit „stick to bottom“; wenn der Nutzer bewusst
  hochgescrollt hat, stattdessen eine „Neue Nachricht“-Pille anzeigen.

#### UI-03 – Agenten-Dropdown wechselt den Session-Agenten nicht

- **Befund:** `ChatPage.tsx:436` setzt nur lokalen State. Die Session behält
  ihren Agenten. Die passende API existiert bereits:
  `POST /session/{id}/agent` (`reactflow/shared/api.ts:215`,
  `quarkus/.../SessionResource.java:96`).
- **Wirkung:** Der Nutzer glaubt, den Agenten gewechselt zu haben; der nächste
  Turn läuft weiterhin mit dem alten Agenten.
- **Änderung:** `Sessions.switchAgent(id, agent)` aufrufen, Fehler sichtbar
  machen und die Auswahl bei laufender Session sperren.

#### UI-04 – „Details“-Checkbox wirkt nicht auf die Historie

- **Befund:** `loadMessages` wird nur beim Session-Wechsel aufgerufen. Beim
  Umschalten von `showDetails` (`ChatPage.tsx:446`) bleiben bereits geladene
  Tool-Karten unverändert.
- **Wirkung:** Die Einstellung scheint defekt; Live- und historische Ansicht
  verhalten sich unterschiedlich.
- **Änderung:** Bei Änderung `loadMessages(sessionId)` neu laden oder
  Tool-Karten clientseitig filtern. Persistenz ist bereits vorhanden.

#### UI-05 – Tote und Platzhalter-Bedienelemente

- Dashboard zeigt „Runs“ fest als `—` (`Dashboard.tsx:30`). Das verstößt
  gegen „Kein Platzhalter-UI“.
- Settings „Backend URL“ wird nur in `Settings.tsx` selbst gelesen, nie für
  Requests verwendet (`Settings.tsx:111`).
- Settings „Theme“ setzt `document.documentElement.dataset.theme`
  (`Settings.tsx:42`), aber es gibt keine `[data-theme]`-Regeln im CSS.
- **Änderung:** Echte Daten bzw. echte Theme-Variablen liefern oder die
  Controls ersatzlos löschen. Keine dritte Option.

#### UI-06 – HITL-Seite veraltet bei offener Seite

- **Befund:** `HITL.tsx:132` lädt Fragen, Permissions und Workflow-Tasks nur
  einmal. Die globale Navigation pollt bereits, die Seite selbst nicht.
- **Wirkung:** Neue Aufgaben erscheinen erst nach manuellem Reload; das
  HITL-Badge ist aktueller als die Seite.
- **Änderung:** Polling alle 5 s nur bei sichtbarem Tab, plus sofortiger
  Refresh über `HITL_TASKS_CHANGED_EVENT` nach Entscheidungen.

#### UI-07 – Mobile Workflow-Editor ist nicht benutzbar

- **Befund:** Der Mobile-Zweig (`EditorPage.tsx:1034`) enthält nur Name,
  Palette, Canvas, 200-px-Node-Liste und Bottom-Sheet. **Kein Save, Validate
  oder Run.** Der Desktop-Zweig beginnt erst bei `EditorPage.tsx:1081`
  (Toolbar ab `:1085`).
  Zusätzlich erzwingt `100vw/100vh` innerhalb der App-Shell Überlauf unter der
  Navigation.
- **Wirkung:** Auf dem Telefon kann ein Workflow angesehen, aber nicht
  gespeichert oder ausgeführt werden.
- **Änderung:** Mobile Editor entweder vollständig bauen (Save/Validate/Run im
  Header, Palette als Bottom-Sheet, Liste ausblendbar) oder klar als
  „Desktop only“ kennzeichnen und die Bearbeitung deaktivieren.

#### UI-08 – Verwaiste Seiten

- `FilesPage.tsx`, `Observe.tsx`, `A2APage.tsx` und `LlmTracePage.tsx`
  existieren, sind aber in `App.tsx` weder importiert noch geroutet.
- **Wirkung:** Toter Code; Funktionen wie Dateimanager, A2A-Übersicht und
  LLM-Trace sind über die UI nicht erreichbar.
- **Änderung:** In die Navigation aufnehmen oder löschen. Keine Seite ohne
  Route im Repository lassen.

#### UI-09 – Zwei konkurrierende Chat-UIs

- Die React-App unter `/` und der Legacy-Chat unter `/core` sind beide
  erreichbar; der Editor verlinkt explizit „Chat (Core)“.
- **Wirkung:** Zwei Implementierungen für dieselbe Aufgabe, unterschiedliche
  Feature-Stände und doppelte Wartung.
- **Änderung:** `/` als kanonisch festlegen. `/core` entweder auf `/chat`
  umleiten oder nach Feature-Parität löschen. Bis dahin als „legacy“ markieren
  und nicht weiter ausbauen.

---

### P1 – Struktur, UX und Konsistenz

#### UI-10 – Navigation und Informationsarchitektur

- **Befund:** Elf flache Top-Level-Links (`App.tsx:22`), kein aktiver Zustand
  außer dem HITL-Badge, auf Mobile eine horizontale Scroll-Leiste.
- **Vorschlag:**

  | Gruppe | Seiten |
  |---|---|
  | Chat | Chat |
  | Build | Workflows, Editor, Agents, Teams (nur wenn aktiv) |
  | Operate | Runs, HITL, MCP |
  | Knowledge | Files, Memory, LLM-Trace |
  | Settings | Settings |

- `NavLink` mit `aria-current` und sichtbarem Aktivzustand; auf Mobile ein
  Menü statt Scroll-Leiste.

#### UI-11 – Chat als echte Konversations-UI

- Session-Auswahl ist ein `<select>` mit Titel, Datum und ID; bei vielen
  Sessions unbrauchbar.
- Agent-, Details- und LLM-Auswahl konkurrieren im Header mit Status und
  Session-Aktionen.
- Fragen und Permissions liegen in Seitenpanels statt im Gesprächsverlauf.
- **Änderung:**
  - Durchsuchbare Session-Sidebar mit „Neue Session“-CTA, Team-Gruppierung,
    Umbenennen und Löschen.
  - Fragen/Permissions als Karten im Verlauf, weil sie den Turn blockieren.
  - Dateien/Tasks/Events/LLM als „Debug“-Drawer.
  - Composer: automatisch wachsen, Enter senden / Shift+Enter neue Zeile,
    klarer Stop-Button.

#### UI-12 – Runs als Observability-Seite

- **Befund:**
  - Detailansicht besteht überwiegend aus `JSON.stringify(detail)`
    (`Runs.tsx:332`).
  - Auto-Refresh lädt alle 3 s die komplette Liste.
  - „Agent-Runs anzeigen“ erzeugt pro Run einen Detailabruf
    (`Runs.tsx:78`).
  - `isMobile` wird nur einmal beim Rendern gelesen (`Runs.tsx:32`).
- **Änderung:** Status-Chips, Filter nach Status/Workflow/Zeitraum, Tabs für
  Summary/Graph/Events/Output, Detaildaten erst beim Öffnen laden,
  `useIsMobile()` verwenden, Live-Events filterbar und lesbar formatieren.

#### UI-13 – Editor-Toolbar und Dirty-State

- **Befund:** 15 gleichrangige Buttons in vielen Farben; „Run“ in Rot;
  kein Dirty-Indikator; kein Schutz vor ungespeichertem Verlassen
  (`EditorPage.tsx:1085` ff.).
- **Änderung:**
  - Primär: Speichern, Validieren, Run.
  - Sekundär: Undo/Redo, Auto-Layout.
  - Overflow: Clear, Reload Node Types, JSON, Save to file, Import/Export.
  - Unsaved-Changes-Guard, optional Autosave.
  - Rechte Property-Panel in Tabs: Node / Inputs / Contract / Agent.

#### UI-14 – Designsystem statt Inline-Styles

- **Befund (statische Zählung):** 728 `style={{...}}`-Props, 80 verschiedene
  Hex-Farben, 44 native `alert`/`confirm`/`prompt`-Aufrufe.
- **Wirkung:** Jede UI-Änderung ist teuer, Zustände und Abstände driften.
- **Änderung:** 6–8 Primitives (`Button`, `Input`, `Card`, `Badge`, `Modal`,
  `Tabs`, `Toast`, `EmptyState`) plus CSS-Variablen. Die `/core`-CSS hat
  bereits brauchbare Tokens (`--bg`, `--panel`, `--accent`). Tailwind ist
  importiert, wird aber praktisch nicht genutzt – entweder konsequent nutzen
  oder entfernen.

#### UI-15 – Rückmeldung und Fehlerbehandlung

- 44 native Dialoge; viele Fehler nur `console.error`, ohne Retry.
- **Änderung:** Zentraler Toast-Queue und `ConfirmDialog` statt
  `alert`/`confirm`/`prompt`; globaler Error-Boundary; konsistente
  Lade-, Leer- und Fehlerzustände mit Retry.

#### UI-16 – Sprache, Titel und Accessibility

- UI mischt Deutsch und Englisch („Loading…“, „Delete“, „Keine offenen
  Fragen.“).
- Browsertitel ist `reactflow` (`reactflow/index.html:8`) statt „QOC“;
  `<html lang="en">` passt nicht zur gemischten Copy.
- Viele klickbare `div`s (Dateibaum, Run-Karten, HITL-Tasks), Icon-Buttons
  ohne `aria-label`, niedrige Kontraste (`#555` auf `#1e1e1e`), fehlende
  Fokus-Stile.
- **Änderung:** Eine Sprache festlegen, Titel/Lang setzen, semantische
  Buttons/Links, Labels, Fokus-Ringe und AA-Kontraste.

#### UI-17 – Responsive Details

- HITL Workflow-Tab nutzt fest `1fr 1fr` (`HITL.tsx:357`) ohne Mobile-Regel.
- Memory-Tabelle hat sieben Spalten ohne horizontales Scroll- oder
  Kartenlayout.
- Runs nutzt `window.innerWidth` statt `useIsMobile`.
- **Änderung:** Kartenlayout unter 768 px, Tabellen in Scroll-Container,
  Breakpoint-Hook überall verwenden.

#### UI-18 – Doppelte MCP-Verwaltung

- `Settings.tsx` und `McpServers.tsx` implementieren nahezu identisch
  Hinzufügen, Auflisten, Reload, Tools und Entfernen.
- **Änderung:** MCP nur auf `/mcp-servers`; Settings verweist dorthin.
  Entfernen bestätigen und Eingaben validieren.

#### UI-22 – Team-Features: Nutzung unvollständig, Definition fehlt

- **Befund:** Der Chat deckt nur den Session-Pfad ab (Team-Session starten,
  Team-Badge); eine UI zur Team-Definition (Pack → Preview → Apply → Undo),
  Team-Detail, Collaboration-Modi und Hiring existiert nicht. Der
  Aktivierungszustand (404 ohne Implementierung, 409 `team_disabled` mit Flag
  aus) wird still verschluckt (`ChatPage.tsx:213`).
- **Wirkung:** Team-Definition, Preview/Undo und Hiring sind nur per API oder
  Workflow-Node erreichbar; im Chat sieht der Nutzer nicht, **warum**
  Team-Optionen fehlen.
- **Änderung:** Siehe Sektion 3 (Ziel-UI für Definition und Nutzung, nur bei
  aktivem Modul).

---

### P2 – Performance und Polish

#### UI-19 – Bundle und Streaming

- Das ausgelieferte JS-Bundle ist ca. 2,1 MB
  (`quarkus/src/main/resources/META-INF/resources/assets/index-CTh0uCHH.js`).
  `EditorPage` importiert ReactFlow und `elkjs` statisch über `App.tsx`.
- Chat rendert bei jedem `TextDelta` die komplette Assistant-Nachricht neu
  (`ChatPage.tsx:100`, `:134`); Markdown wird pro Delta über den gesamten
  Text geparst.
- **Änderung:** `React.lazy` für Editor/Workflows/Runs/Agents; Chat-Updates
  per `requestAnimationFrame` oder Intervall bündeln; Permission-Polling von
  700 ms auf Event oder mindestens 2 s senken.

#### UI-20 – Weitere N+1-Abfragen

- `Workflows.tsx:21` lädt für jeden Workflow die komplette Definition, nur um
  den Namen zu erhalten.
- Runs lädt Detaildaten für alle Runs, sobald „Agent-Runs“ aktiv ist.
- **Änderung:** Listen-Endpunkt mit Name/Status/Owner/UpdatedAt; Details
  lazy pro Auswahl.

#### UI-21 – Polish

- Codeblöcke im Chat: Syntax-Highlighting, Copy-Button, bessere
  Markdown-Typografie.
- Session umbenennen und forken direkt in der UI.
- Command Palette und Tastaturkürzel (`g c`, `g r`, `?`).
- Theme: entweder echte Light-Variante über Tokens oder Setting entfernen.

---

## 3. Team-Features: Ziel-UI für Definition und Nutzung (optional)

> **Optionalität ist der Normalfall, nicht der Ausnahmefall.** Das Team-Modul
> ist ein profilgated Bounded Context: Implementation nur mit `-Pteam` im
> Build, Betrieb nur mit `qoc.team.enabled=true`
> (`application.properties:428`, Env `QOC_TEAM_ENABLED`). Ohne Implementierung
> antwortet `/api/teams` 404 `team_not_found`; mit Implementierung, aber Flag
> aus, 409 `team_disabled` (`TeamResource.java:66`, `TeamErrors.java`). Chat
> und Workflow laufen in beiden Fällen unberührt weiter – die UI muss dasselbe
> garantieren.

### 3.1 Ist-Zustand

**Nutzung (vorhanden):**

- Session-Aktionsmenü bietet `+ Team: <name>` pro sichtbarem Team
  (`ChatPage.tsx:415` ff., Daten via `GET /api/teams` → `Teams.list()`,
  `shared/api.ts:198`).
- `Teams.openSession(teamId)` (`POST /api/teams/{id}/sessions`) legt eine
  gebundene Session an; die Session-Liste zeigt `Team: <name>`
  (`ChatPage.tsx:410`).
- Für Team-Sessions ersetzt das Team-Badge das Agenten-Dropdown
  (`ChatPage.tsx:430-434`) – der Lead wird nur intern adressiert.
- Der Prompt läuft über den gewöhnlichen `POST /session/{id}/prompt`-Pfad;
  `SessionResource` delegiert gebundene Sessions an `TeamChatPort`
  (`SessionResource.java:283-293`). Kein separater Frontend-Pfad nötig.
- Tests: `TeamChatApiTest` (HTTP) und `reactflow/e2e/chat-team.spec.ts`
  (gemockte Team-Session).

**Lücken (Nutzung):**

- Kein `teamsEnabled` in `/config.js` (`UiConfigResource.java`); die UI
  entdeckt Teams nur per `Teams.list().catch(() => [])`
  (`ChatPage.tsx:213`). 404 (Modul fehlt), 409 (deaktiviert), 403 (kein
  Zugriff) und Netzwerkfehler sehen identisch aus – die Team-Optionen
  verschwinden still.
- `Teams.session(sessionId)` (`shared/api.ts:203`) wird nirgends verwendet;
  die Bindung kommt über `SessionDto.teamId/teamName`.
- Team-Antworten liefern `contributors` und Token-Zahlen
  (`TeamDtos.answerBody`); der Chat zeigt nur Text.

**Definition (fehlt komplett):** keine Seite für Pack-Auswahl, `asks`,
Preview, Apply, Undo, Team-Detail, Policy, Hiring.

### 3.2 Ziel-UI: Definition (Route `/teams`, nur sichtbar wenn aktiv)

1. **Teams-Liste** – `GET /api/teams` liefert `TeamSummaryDto`
   (`id`, `name`, `description`, `projectId`, `leadAgentId`, `memberCount`).
   Karte pro Team mit Aktionen: „Chat öffnen“ (openSession), „Detail“,
   „Undo“ (letzte Creation).
2. **Team anlegen (pack-basiert, Standardweg)** –
   - Pack wählen (`packId`; mitgeliefert: `coding-team` mit Lead, Builder,
     Reviewer und einem `ask`: „Which repository…“,
     `qoc-team/src/main/resources/team-packs/coding-team.json`),
   - `asks` als Formularfelder → `answers`-Map,
   - optional `names`-Overrides (Slot → Anzeigename),
   - erweitert (eingeklappt): `members` (bestehende `agentId`/`role`/`lead`
     statt Pack), `policy` (`routingMode` auto/direct/discuss/delegate,
     `hiringMode` ask/auto, Caps), `workspaceHint`.
   - `persistAgents` default `false` und mit Hinweis: Preview meldet
     `requiresApproval`, Apply wird ohne Approval-Quelle **fail-closed** mit
     422 `team_policy_denied` abgelehnt
     (`TeamProvisioner.java:143-160`). Kein Toggle ohne funktionierende
     Approval-Quelle anbieten.
3. **Preview-Schritt (Pflicht vor Apply)** – `POST /api/teams/preview`
   liefert geplante Agenten/Skills/Routinen, `warnings`, `errors`,
   `requiresApproval` + `approvalReason`. Die UI zeigt:
   - `errors` blockieren Apply,
   - `warnings` sind sichtbar, aber nicht blockierend,
   - `requiresApproval` erklärt, dass Apply abgelehnt wird.
4. **Apply** – `POST /api/teams` mit `Idempotency-Key` (UI generiert UUID);
   Ergebnis zeigt erstellte Agenten/Skills/Routinen und die `creationId`
   (kopierbar, Basis für Undo). 403 `team_forbidden` („only a team owner may
   create a team here“) als Klartext anzeigen.
5. **Undo** – `POST /api/teams/{id}/undo?creation=<id>` mit Bestätigung;
   Ergebnis zeigt `removed`/`kept` (beabsichtigte Behalte-Elemente erklären).
6. **Team-Detail** – `GET /api/teams/{id}` (`TeamView`: Mitglieder mit
   Rolle/Lead, Policy, `createdAt`); Mitglieder verlinken auf die
   Agents-Seite (Team-Mitglieder sind Agenten).

### 3.3 Ziel-UI: Nutzung im Chat

- Session-Sidebar (siehe UI-11) mit Team-Gruppierung und „Team-Session
  starten“ als CTA pro Team.
- Composer-Modi für Team-Sessions: **Direct / Discuss / Delegate**, gestützt
  auf `POST /api/teams/{id}/route|answer|discuss|delegate`. Der
  Routing-Hinweis (`CollaborationHint`: `kind`, `suggestedSpeakers`,
  `reason`) ist ein Vorschlag vor dem Senden – die Facade prüft Sprecher
  und Limits serverseitig erneut.
- Antwort-Rendering: `contributors` als Sprecher-Badges, Token-Zahlen im
  Meta-Bereich, `meta` nur im Debug-Drawer.
- Fehlerzustände unterscheidbar:
  - 404 `team_not_found` → „Team-Modul nicht installiert (Build ohne
    `-Pteam`)“,
  - 409 `team_disabled` → „Teams deaktiviert (`QOC_TEAM_ENABLED=true`
    setzen)“ – betriff auch den Prompt auf eine bestehende Team-Session,
    weil die Bindung sichtbar bleibt (`SessionResource.java:283`),
  - 403 `team_forbidden`, 422 `team_policy_denied` → Klartext aus
    `message`.

### 3.4 Ziel-UI: Workflow-Integration

- Die Node-Typen `team_apply`, `team_discuss`, `team_delegate`, `team_hire`
  erscheinen bei aktivem Modul automatisch in Palette und Katalog, weil
  `TeamNodeContributors` die generischen SPIs bedient
  (`TeamNodeContributors.java:25-49`, Merge über
  `NodeTypeCatalogService`/`/api/node-types`).
- Lücke: Die Deskriptoren setzen `ui = null` und ein leeres `inputSchema`
  (`TeamNodeDescriptors.java:33-41`). Damit rendert das `NodeConfigPanel`
  generisch, `team_id` (Pflicht, `TeamNodeHandlers.java:88-90`) wird erst zur
  Laufzeit bemängelt, und `GraphCompiler` validiert es statisch nicht.
  → `ui.fields` und `inputSchema` mit Pflichtfeld `team_id` ergänzen; dann
  validieren Editor-Save/Run den Node vorab.

### 3.5 Gating und Degradation („optional wenn aktiv“)

1. `UiConfigResource` erweitert `/config.js` um `teamsEnabled`
   (`Instance<TeamFacade>` auflösbar **und** `qoc.team.enabled=true`), analog
   zu `workflowsEnabled` (`UiConfigResource.java:34`).
2. `App.tsx` filtert Navigation und Route `/teams` daran (Muster wie
   `WORKFLOW_NAV`), statt Team-Optionen still zu verbergen.
3. `ChatPage` ersetzt das pauschale `catch(() => [])` durch
   Statusunterscheidung: bei 404/409 keine Team-Optionen plus einmaliger
   Hinweis im Ereignis-Panel; echte Fehler (Netzwerk, 5xx) bleiben sichtbar
   (kein stiller Fehlschlag, siehe UI-15).
4. Architekturgrenze bleibt: Die UI importiert nur HTTP-Endpunkte und
   `qoc-team-api`-Typen (nie `qoc-team`-Implementierungen); der Default-Build
   bleibt teamfrei (ArchUnit, `TeamArchitectureTest`).

### 3.6 Backend-Lücken, die die UI braucht

| Lücke | Vorschlag | Warum |
|---|---|---|
| Offene Hire-Entscheidungen sind nicht auflistbar (`POST /hires` und `POST /hires/{id}/decision` existieren, kein `GET`) | `GET /api/teams/{id}/hires` (nur `pending`) oder Aufnahme in `/api/hitl/summary` | Sonst kann die UI „Offene Einstellungen“ nicht rendern; `HireDecision` braucht eine sichtbare Inbox |
| `persistAgents=true` ohne Approval-Quelle endet immer in 422 | Approval-Quelle definieren (z. B. Admin-Entscheidung im HITL-Flow) oder Toggle aus UI verbannen | Fail-closed ist korrekt; die UI darf keine Option anbieten, die garantiert scheitert |
| Team-Deskriptoren ohne `ui.fields`/`inputSchema` | Felder für `team_id` (+ Prompt-Argumente) deklarieren | Vorab-Validierung im Editor statt Laufzeitfehler im Run |
| Teams außerhalb des Undo-Fensters sind nur lesbar | Löschung/Archivierung als Owner-Aktion definieren (heute nur `undo(creationId)`) | Lebenszyklus-Ende fehlt |

---

## 4. Empfohlene Reihenfolge

| Iteration | Inhalt | Aufwand |
|---|---|---|
| 1 – Vertrauen reparieren | UI-01 bis UI-09: Chat-Bugs, tote Controls, HITL-Frische, verwaiste Seiten, Mobile-Editor-Gate | 1–2 PT |
| 2 – Struktur | UI-10 bis UI-13: Navigation/IA, Chat-Sidebar, Runs-Detailansicht, Editor-Toolbar | 3–5 PT |
| 3 – Fundament | UI-14 bis UI-18: Design-Tokens, Primitives, Dialoge, Sprache/A11y, Responsive | 3–5 PT |
| 4 – Performance/Polish | UI-19 bis UI-21: Lazy Loading, Streaming-Throttle, N+1, Komfort | 2–3 PT |
| 5 – Team-UI (optional) | UI-22 + Sektion 3: `/teams` (Preview→Apply→Undo), Chat-Modi, Gating über `/config.js`; nur wenn `-Pteam` aktiv | 2–3 PT |

**Begründung:** Iteration 1 beseitigt falsche Bedienung und Platzhalter, ohne
Architekturumbau. Erst danach lohnt sich ein Redesign, weil sonst alte Muster
in das neue System wandern. Die Team-UI baut auf Iteration 2 (Session-Sidebar)
auf und ist bewusst letzte: sie ist ein Add-on für einen optionalen
Bounded Context und darf Default-Build und Chat nicht berühren.

**Stand:** Iterationen 1–3 und 5 sind weitgehend umgesetzt (Sektion 10);
offen sind vor allem Iteration 4 (Lazy Loading, N+1, Streaming-Throttle) und
der Designsystem-/A11y-Rest aus Iteration 3.

---

## 5. Abnahmekriterien

- Kein sichtbares Bedienelement ohne Funktion (Dashboard, Settings, Theme).
- Chat: „Interrupt“ bricht ab; Auto-Scroll folgt dem Stream; Agent-Wechsel
  persistiert über `POST /session/{id}/agent`; Details-Toggle aktualisiert die
  Historie.
- HITL zeigt neue Aufgaben innerhalb von 5 s ohne manuellen Reload.
- Jede Seite unter `reactflow/src/pages` ist geroutet oder gelöscht.
- Mobile Editor: Save/Validate/Run vorhanden oder Bearbeitung explizit
  gesperrt.
- Navigation hat einen sichtbaren aktiven Zustand und eine Mobile-Variante
  ohne horizontales Scrollen.
- Keine `alert`/`confirm`/`prompt`-Aufrufe in neuen oder geänderten
  Komponenten; bestehende werden schrittweise ersetzt.
- Neue Komponenten verwenden Design-Tokens und Primitives.
- Initiales Bundle ohne Editor/ReactFlow/elkjs; Chat bleibt unter 100 ms
  interaktiv.

**Team-Features (nur bei aktivem Modul):**

- `/config.js` exponiert `teamsEnabled`; Navigation und Route `/teams` folgen
  dem Flag wie bei `workflowsEnabled`.
- Team-Inaktivität ist als Zustand sichtbar (404 „Modul nicht installiert“,
  409 „Teams deaktiviert“), nicht als still verschwundene Option; der
  Default-Build bleibt ohne Team-Spuren.
- Team-Anlegen läuft über Preview → Apply mit `Idempotency-Key`; das
  Ergebnis zeigt erstellte Agenten/Skills/Routinen und die `creationId`.
- `persistAgents=true` wird nur mit funktionierender Approval-Quelle
  angeboten; ohne sie erklärt die UI die 422-Ablehnung vorab.
- Undo zeigt `removed`/`kept` und bestätigt vor der Ausführung.
- Team-Sessions: Sidebar-CTA, Team-Badge, Composer-Modi
  (Direct/Discuss/Delegate) mit Routing-Hinweis, Sprecher-Badges aus
  `contributors`.
- `team_apply`/`team_discuss`/`team_delegate`/`team_hire` erscheinen nur bei
  aktivem Modul in der Palette und tragen `ui.fields`/`inputSchema` für das
  Pflichtfeld `team_id`.

---

## 6. Nicht-Ziele

- Kein vollständiges Redesign in einem Schritt.
- Keine Änderung der Workflow-Engine oder der REST-Semantik.
- Keine neuen Features, solange P0 offen ist.
- Kein Ausbau des Legacy-Chats `/core`.
- Kein Team-Backend-Umbau im Rahmen des UI-Reviews; Sektion 3.6 nennt nur die
  minimalen API-Lücken, ohne die die UI nichts anzeigen kann.

---

## 7. Offene Fragen – entschieden (2026-12-09)

| # | Frage | Entscheidung (Best Practice) |
|---|---|---|
| 1 | Ist `/core` als Fallback für Deployments ohne Workflow-Modul erforderlich? | **Ja, bleibt.** Engine-only-Deployments liefern `/core` als einzige Chat-UI (STATUS „Outer Skin"). Im Full-UI-Editor wird der irreführende Link „Chat (Core)" entfernt; `/core` wird als legacy markiert und nicht weiter ausgebaut. |
| 2 | Zielsprache der UI: Deutsch, Englisch oder zweisprachig? | **Deutsch für UI-Copy, englische Fachtermini** (Run, HITL, MCP, JSON). Docs und Voice sind deutsch; reine Knopf-Labels bleiben kurz. Umgesetzt in den geänderten Seiten (`index.html` auf `lang="de"`, Titel „QOC"). |
| 3 | Mobile Editor: vollständige Bearbeitung oder nur Ansicht? | **Vollständige Bearbeitung.** Mobile Toolbar mit Neu/Speichern/Undo/Redo/Prüfen/Run/Liste; die Overlays (Run, Liste, JSON) sind nun in beiden Layouts verfügbar. |
| 4 | Theme: echte Light-Variante oder Setting entfernen? | **Setting entfernen.** „Löschen schlägt Erweitern": Dark ist Standard, CSS-Variablen kommen mit dem Designsystem. Das tote Control ist aus `Settings.tsx` entfernt. |
| 5 | Dashboard: operative Startseite oder streichen? | **Operative Startseite.** Backend-Status, Workflows, aktive Runs (echte Liste), offene HITL – alle Kacheln zeigen gemessene Daten, Lade- und Fehlerzustände sind unterscheidbar. |
| 6 | Team-Verwaltung: eigene Gruppe oder Unterseite der Agents? | **Eigene Route `/teams` in der Gruppe „Erstellen"** (nur sichtbar bei aktivem Modul). Mitglieder-Details verlinken fachlich auf Agents; Team-Anlegen ist ein eigener Lebenszyklus (Preview/Apply/Undo) und verdient einen eigenen Ort. |
| 7 | Hire-Inbox: neues `GET /api/teams/{id}/hires` oder HITL-Summary? | **Eigenes `GET /api/teams/{id}/hires`** auf der Team-Detailseite. Ownership-Kontext bleibt im Team (requireTeam), das HITL-Inbox bleibt für Fragen/Permissions/Gates. Implementiert in `TeamResource` + `TeamFacade.hires`. |
| 8 | Composer-Modi (Discuss/Delegate) auch im Chat? | **Ja.** Team-Sessions bekommen einen Modus-Selector (Automatisch/Direkt/Diskussion/Delegation) auf `POST /api/teams/{id}/answer|discuss|delegate`; „Automatisch" nutzt den bestehenden Prompt-Pfad über `TeamChatPort`. |
| 9 | Approval-Quelle für `persistAgents=true`? | **Bis zur Definition keinerlei UI-Toggle.** `persistAgents` wird immer `false` gesetzt (`buildTeamSpec`); die Preview zeigt `requiresApproval`/`approvalReason`, und die UI erklärt, dass Apply ohne Approval-Quelle fail-closed in 422 endet. |

---

## 8. Evidenz

- **Chat:** `reactflow/src/features/chat/ChatPage.tsx:100`, `:315`, `:328`,
  `:436`, `:446`, `:460`, `:483`
- **Legacy-Chat:** `reactflow/core/src/main.ts:99`
- **Routing/Navigation:** `reactflow/src/App.tsx:22`, `:145`
- **Dashboard/Settings:** `reactflow/src/pages/Dashboard.tsx:30`,
  `reactflow/src/pages/Settings.tsx:42`, `:111`
- **HITL:** `reactflow/src/pages/HITL.tsx:132`, `:357`
- **Runs:** `reactflow/src/pages/Runs.tsx:32`, `:78`, `:332`
- **Editor:** `reactflow/src/EditorPage.tsx:1034` (Mobile-Zweig),
  `:1081` (Desktop-Return), `:1085` (Toolbar)
- **Agent-Switch-API:** `reactflow/shared/api.ts:215`,
  `quarkus/src/main/java/de/augmentia/oc/engine/http/SessionResource.java:96`
- **Titel:** `reactflow/index.html:8`
- **Bundle:** `quarkus/src/main/resources/META-INF/resources/assets/index-CTh0uCHH.js`
- **Team-Nutzung (Chat):** `reactflow/src/features/chat/ChatPage.tsx:213`,
  `:410`, `:415` ff., `:430-434`;
  `reactflow/shared/api.ts:198-204` (`Teams.list/openSession/session`);
  `quarkus/src/main/java/de/augmentia/oc/engine/http/SessionResource.java:283-293`
  (`TeamChatPort`-Prompt-Pfad)
- **Team-Definition (API):**
  `quarkus/src/main/java/de/augmentia/oc/engine/http/TeamResource.java`
  (`list`, `get`, `preview`, `apply`, `undo`, `openSession`, `attachSession`,
  `route`, `answer`, `discuss`, `delegate`, `proposeHire`, `decideHire`),
  `TeamDtos.java` (`TeamSpecDto`, `TeamSummaryDto`, `answerBody`),
  `qoc-team-api/.../TeamFacade.java`, `TeamView.java`, `TeamPreview.java`,
  `TeamResult.java`, `UndoResult.java`, `HireDecision.java`,
  `CollaborationHint.java`
- **Team-Fail-closed:** `qoc-team/src/main/java/de/augmentia/qoc/team/app/TeamProvisioner.java:143-160`
  (`requiresApproval`/`PolicyDenied` für `persistAgents`)
- **Team-Gating:** `quarkus/src/main/resources/application.properties:428`
  (`QOC_TEAM_ENABLED`), `TeamErrors.java` (404/409/422-Mapping),
  `quarkus/src/main/java/de/augmentia/oc/engine/http/UiConfigResource.java`
  (kein `teamsEnabled`)
- **Team-Nodes:** `qoc-team/src/main/java/de/augmentia/qoc/team/workflow/TeamNodeDescriptors.java:14-17, 33-41`
  (Typen, `ui = null`), `TeamNodeHandlers.java:88-90` (`team_id` Pflicht),
  `qoc-team-quarkus/.../TeamNodeContributors.java:25-49`
- **Team-Pack:** `qoc-team/src/main/resources/team-packs/coding-team.json`
- **Team-Tests:** `quarkus/src/test/java/de/augmentia/oc/engine/http/TeamChatApiTest.java`,
  `reactflow/e2e/chat-team.spec.ts`
- **Zählung:** 728 Inline-Style-Props, 80 Hex-Farben, 44 native Dialoge
  (Stand 2026-12-09, statische Suche).

---

## 9. UI-Modi: Einfach und Experte (geprüft, entschieden, umgesetzt)

**Prüfung:** Zwei Zielgruppen nutzen dieselbe UI – Operatoren („Was läuft,
was muss ich entscheiden?") und Entwickler („Warum bricht der Node ab?").
Ein Dichte-Regler ist billiger als zwei Apps und passt zu „Weniger
Einstellungen, bessere Defaults": ein persisted Modus, kein Per-Page-Toggle.

**Entscheidung:** Modus `simple` (Default) und `expert`, persisted in
`localStorage` (`qoc.uiMode`), Umschalter in Navigation und Settings.
Der Modus ändert **nur die Darstellung** – Routes bleiben erreichbar
(Deep-Links), Rechte ändern sich nie.

**Regelwerk (umgesetzt):**

| Fläche | Einfach | Experte |
|---|---|---|
| Navigation | Chat, Workflows, Agents, Teams, Runs, HITL, Dateien, Memory, Settings | zusätzlich Editor, Testbench, MCP, A2A, LLM-Trace |
| Runs-Detail | Status-Chip, Name, Ergebnis, aktueller Node | zusätzlich Raw-JSON, Session-ID, Startzeit, Live-Stream |
| HITL-Workflow-Detail | Titel, Workflow, Assignee, Entscheidung | zusätzlich `input`-Rohdaten |
| Chat | Konversation, Fragen, Permissions | zusätzlich Tool-Details-Toggle, LLM-Trace, „Letzte Aufgabe"-Panel |
| Teams | Liste, Wizard, Preview-Signal, Hires | zusätzlich IDs (creation, hire, member, lead), Slot-Name-Overrides, Preview-JSON |
| Settings | Modus, Reload, Workspace, MCP-Link | identisch (keine toten Controls mehr) |

Implementierung: `reactflow/src/uiMode.ts` (persisted, Custom-Event,
`useUiMode()`), Konsum in `App.tsx`, `ChatPage.tsx`, `Runs.tsx`,
`HITL.tsx`, `Teams.tsx`. Getestet in `uiMode.test.ts` (Vitest).

---

## 10. Umsetzungsstand (2026-12-09)

**Umgesetzt:**

| Befund | Umsetzung |
|---|---|
| UI-01 | `send()` bricht bei laufendem Turn ab; „Senden" ist deaktiviert, separater „Stop" ruft `Sessions.interrupt` (`ChatPage.tsx`) |
| UI-02 | Auto-Scroll mit „stick to bottom" (`messagesRef`, `onMessagesScroll`, Reset beim Session-Wechsel) |
| UI-03 | Agenten-Dropdown ruft `POST /session/{id}/agent` (`changeAgent`), bei laufendem Turn gesperrt, Fehler im Status |
| UI-04 | „Tool-Details"-Toggle lädt die Historie neu |
| UI-05 | Dashboard zeigt echte Werte (Backend, Workflows, aktive Runs, offene HITL); Settings ohne Theme/Backend-URL, MCP nur noch Link |
| UI-06 | HITL pollt alle 5 s (sichtbarkeitsgegart) und reagiert auf `HITL_TASKS_CHANGED_EVENT`; Fehler als Inline-Banner statt `alert` |
| UI-07 | Mobile Editor: Save/Validate/Run/Undo/Redo/List-Toolbar, Overlays geteilt, `100vw/100vh` → `100%`, kein `prompt()` beim Node-Anlegen |
| UI-08 | `/files`, `/a2a`, `/llm-trace` geroutet; `Observe.tsx` gelöscht (Duplikat von Runs); `/teams` bei aktivem Modul |
| UI-09 | „Chat (Core)"-Link aus dem Editor entfernt; `/core` bleibt als Engine-only-Fallback (Entscheidung 1) |
| UI-10 | `NavLink` mit aktivem Zustand, Gruppen Erstellen/Betrieb/Wissen, Mobile-Menü statt Scroll-Leiste |
| UI-11 (Teil) | Composer: Enter sendet, Shift+Enter neue Zeile; Team-Modi (Entscheidung 8) |
| UI-12 (Teil) | `useIsMobile()` in Runs; Auto-Refresh default an (5 s, sichtbarkeitsgegart); Raw-JSON/Live-Stream nur im Experten-Modus; `alert` durch Inline-Notices ersetzt |
| UI-15 (Teil) | Keine neuen `alert/confirm`; HITL- und Runs-Fehler inline; Team-Undo über `ConfirmDialog` |
| UI-16 (Teil) | Titel „QOC", `lang="de"`; Run-Button nicht mehr rot (Workflows) |
| UI-22 + Sektion 3 | Team-Wizard `/teams` (Pack laden → `asks` → Preview → Apply mit Idempotency-Key → Undo), Team-Detail mit offenen Hires (Annehmen/Ablehnen), Team-Chat-CTA; `teamsEnabled` in `/config.js`; 404/409 unterscheidbar statt stillem `catch`; `GET /api/teams/packs/{id}` und `GET /api/teams/{id}/hires` ergänzt |
| Blocker (2026-12-09): `projectId='prj_default'` war formatungültig → Preview/Apply 400 | Projekt-ID kommt jetzt aus `GET /api/workspace` (`location.project.id`, motor-seitig pro Workspace abgeleitet, sobald eine Session existiert); deterministischer Fallback `prj_` + 64 Hex-Zeichen sonst; `teams-features.spec.ts` assertiert die abgeleitete ID |
| Member-Picker (2026-12-09, Plan-Review Punkt 1) | `GET /api/teams/agents?project=...` über `TeamFacade.agents` (mayUse-gefiltert, `AgentInfo` mit Tools und `persistent`); UI-Modus „Bestehende Agenten" mit Kandidatenliste, Rollenfeld und exklusivem Lead; Preview erst bei vollständiger Auswahl mit genau einem Lead (`membersAreComplete`) |
| Pack-Tool-Hinweis + Detail-Links (2026-12-09, Plan-Review Punkte 3+4) | Hinweis unter der Pack-Beschreibung (Tools/Permissions kommen aus dem Host, nicht aus dem Pack); Team-Detail verlinkt persistente Mitglieder auf `/agents?agent=<name>` (Agent-Editor), Pack-Agenten werden als `session-lokal` gekennzeichnet |

**Bewusst offen (Backlog, siehe Iterationen 3–4):**

- UI-11 Rest: durchsuchbare Session-Sidebar (statt `<select>`).
- UI-13 Rest: Editor-Toolbar-Hierarchie/Overflow, Dirty-Guard, rechte Panel-Tabs.
- UI-14: Design-Tokens + Primitives statt Inline-Styles (Größenordnung unverändert).
- UI-16 Rest: A11y-Pass (Fokus-Ringe, Kontraste, klickbare `div`s zu Buttons).
- UI-19/20: `React.lazy` (Bundle bleibt ~2,1 MB), Workflows-Liste ohne N+1, Markdown-Streaming-Throttle.
- Team: Undo nur direkt nach dem Anlegen (creationId im UI-State); ein Auflisten früher Creations wäre ein neues GET.
- Team-Detail: direkte Member-Bearbeitung (TeamFacade.updateMember mit Lead-Invariante) und Team-Archivierung sind bewusst verschobene Folgeslices; aktuell führt der Agent-Editor-Link für persistente Mitglieder, Pack-Agenten bleiben `session-lokal`.
- Team-Projekt: echte Projekt-Auswahl (mehrere Projekte, Picker) existiert nicht; aktuell gilt die abgeleitete Workspace-Projekt-ID aus `GET /api/workspace` mit deterministischem Fallback, solange keine Session existiert.

**Verifikation:** `npm run typecheck` grün; Vitest 30/30; Playwright 16/16;
`qoc-team` 39/39 (inkl. neues `TeamFacadeReadsTest` 5/5); quarkus
`TeamChatApiTest`, `UiConfigResourceTest`, neues `UiConfigTeamsFlagTest` grün
im Default- **und** `-Pteam,addons-full`-Profil; `TeamArchitectureTest`/
`TeamExtensionWiringTest` 9/9; Docs-Check grün. Vollständiges
`./run/ci.sh` (ganzes Reaktor, JaCoCo, ArchUnit) wurde nicht durchgeführt.

---

## 11. Weitere optionale Verbesserungen für Klarheit (Backlog)

1. **Seitentitel je Route** (`document.title = 'Runs · QOC'`): Browser-Tabs
   und Historie werden selbsterklärend.
2. **Empty States mit Handlungsempfehlung:** „Keine Runs — starte einen
   Workflow (→ Workflows)" statt „Keine Runs vorhanden."
3. **Status-Legende:** einmalige Erklärung der Statusfarben auf Runs/HITL
   (Tooltip oder Klappzeile).
4. **Laufzeitanzeige bei Runs:** „läuft seit 3 min" statt nur `RUNNING`.
5. **Onboarding im leeren Chat:** drei Beispiel-Prompts als klickbare Chips
   und ein Hinweis auf Team-Sessions.
6. **Skeleton-Loader** statt „Lade…" für Listen (Runs, Workflows, Teams).
7. **Fehlerkarten mit Retry** (einheitliches Muster für alle API-Fehler).
8. **Tooltips/`aria-label` für Icon-Buttons** (⤢, ×, 🗑) in Chat, Files, Editor.
9. **Metadaten einklappbar:** IDs und Zeitstempel unter „Technische Details"
   (Experten-Modus macht das teilweise, einheitlich wäre besser).
10. **Command Palette** (`⌘K`) mit Sprüngen zu Chat/Runs/HITL/Teams – erst
    nach dem Designsystem sinnvoll.
11. **Chat-Codeblöcke:** Copy-Button und Syntax-Highlighting.
12. **Teams-Lifecycle:** GET für frühere Creations + Archivieren/Löschen als
    Owner-Aktion (heute nur Undo im Fenster).
