# Plan: Frontend-Ausgabelimit und konsistentes Tool-Checkbox-Verhalten

> **Status:** Entwurf (2026-11-23)  
> **Projekt:** `qoc`  
> **Bereich:** `reactflow` Frontend, optional Backend `SessionDtos`/`SessionMessageResource`

---

## 1. Ziel

1. Die Frontend-Ausgabe begrenzen (z. B. 100 Ausgaben oder 1000 Zeilen), aber
   ältere Nachrichten weiterhin erreichbar machen.
2. Die Tool-Checkbox (`showDetails`) so reparieren, dass:
   - bei ausgeschalteter Checkbox keine Tool-Calls angezeigt werden, auch nach
     Reload/Session-Wechsel;
   - bei eingeschalteter Checkbox historische und live Tool-Calls angezeigt
     werden.

---

## 2. Ausgangslage

### 2.1 Frontend

- `events` ist bereits auf 10 Einträge begrenzt:
  `setEvents((prev) => [text, ...prev].slice(0, 10))`.
- `messages` wird in `loadMessages` vollständig geladen und komplett gerendert.
- Tool-Ergebnisse werden im Backend auf 800 Zeichen gekürzt.
- Tool-Call/Input werden im Frontend auf 1500/4000 Zeichen gekürzt.
- `showDetails` startet als `false` und wird nicht persistiert.
- `loadMessages` rendert Tool-Zeilen immer, unabhängig von `showDetails`.
- Live-SSE blendet `ToolCallRequested`/`ToolResultProvided` aus, wenn
  `showDetails === false`.

### 2.2 Backend

- `GET /session/{id}/messages` liefert alle Nachrichten.
- `GET /session/{id}/message?limit=...&cursor=...` liefert paginierte
  Nachrichten.
- `SessionDtos.message(...)` enthält immer `tools`, unabhängig von einer
  Details-Einstellung.

---

## 3. Problem 1: Unbegrenzte Frontend-Ausgabe

### Symptome
- Lange Sessions können sehr viele Nachrichten rendern.
- Tool-Ausgaben und Events können die UI verlangsamen.
- Nach Reload werden alle historischen Nachrichten erneut gerendert.

### Plan

#### 3.1 Frontend-Windowing
- `messages` vollständig im State behalten.
- Nur die letzten `N` Nachrichten rendern, z. B. 200.
- Button „Ältere Nachrichten anzeigen“ erhöht das Fenster.
- Optional: virtuelle Liste für sehr lange Verläufe.

#### 3.2 Tool-Ausgaben begrenzen
- Tool-Call/Input bereits auf 1500 Zeichen begrenzt.
- Tool-Result bereits auf 4000/800 Zeichen begrenzt.
- Optional konfigurierbare Limits.

#### 3.3 Backend-Paging nutzen
- Frontend nutzt `/session/{id}/message?limit=...` statt `/messages`.
- Cursor/`after` für inkrementelles Nachladen.

#### 3.4 SSE-Events begrenzen
- `events` auf 10 behalten oder konfigurierbar machen.
- Ältere Events optional über „Show all events“.

### Akzeptanz
- Keine unbounded Render-Liste.
- Nutzer kann ältere Nachrichten nachladen.
- Tool-Ausgaben bleiben lesbar.
- Kein Datenverlust.

---

## 4. Problem 2: Tool-Checkbox-Verhalten

### Symptome
- Bei ausgeschalteter Checkbox erscheinen nach Reload trotzdem Tool-Calls.
- Bei bestehender Session können Tools fehlen oder inkonsistent sein.
- Live- und historische Darstellung folgen unterschiedlichen Regeln.

### Plan

#### 4.1 Persistenz
- `showDetails` und `showLlm` in `localStorage` speichern.
- Beim App-Start aus `localStorage` laden.

#### 4.2 Historische Darstellung konsistent machen
- In `loadMessages` Tool-Zeilen nur dann ergänzen, wenn `showDetails === true`.
- Wenn Checkbox aus ist, keine Tool-Zeilen rendern, auch nach Reload.

#### 4.3 Live- und historische Darstellung vereinheitlichen
- Eine zentrale Funktion `renderMessageWithTools(message, showDetails)` verwenden.
- SSE und Initial-Load nutzen dieselbe Regel.

#### 4.4 Optionales Backend-Filtering
- `/session/{id}/messages?details=true|false` einführen oder
  `SessionDtos.message(..., includeTools)` nutzen.
- Wenn `details=false`, Backend sendet keine `tools`.
- Reduziert Payload und verhindert clientseitige Inkonsistenz.

#### 4.5 UX-Verbesserung
- Checkbox-Label: „Show tool details“.
- Hinweis: „Tool details are hidden; enable to see tool calls.“
- Optional: separater Toggle für „Show tool output“.

### Akzeptanz
- Bei ausgeschalteter Checkbox werden keine Tool-Calls angezeigt, auch nach
  Reload.
- Bei eingeschalteter Checkbox werden historische und live Tool-Calls
  angezeigt.
- Einstellung überlebt Page Reload und Session-Wechsel.

---

## 5. Priorisierte Umsetzung

1. Frontend-Persistenz von `showDetails`/`showLlm`.
2. `loadMessages` respektiert `showDetails`.
3. Optionales Backend-`details`-Flag.
4. Output-Windowing für `messages`.
5. Tests:
   - Unit: `loadMessages` mit/ohne Details.
   - E2E: Checkbox aus → Reload → keine Tools.
   - E2E: Checkbox an → Reload → Tools sichtbar.

---

## 6. Nicht-Ziele

- Keine Änderung der Backend-Tool-Ausführung.
- Keine Änderung der SSE-Protokollstruktur.
- Keine komplette UI-Neugestaltung.

---

## 7. Offene Entscheidungen

1. Soll `showDetails` global oder pro Session gespeichert werden?
2. Soll das Output-Window standardmäßig 100, 200 oder 500 Nachrichten betragen?
3. Soll das Backend bei `details=false` Tool-Daten gar nicht senden oder nur
   das Frontend ausblenden?
