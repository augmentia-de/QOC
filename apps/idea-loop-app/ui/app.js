const $ = (s) => document.querySelector(s);
const $$ = (s) => Array.from(document.querySelectorAll(s));

const state = { user: 'dev', workspace: '', runs: [], selected: null, detail: null };

function headers() {
  return { 'Content-Type': 'application/json', 'X-QOC-User': state.user };
}

async function api(path, opts = {}) {
  const res = await fetch(path, { headers: headers(), ...opts });
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  if (!res.ok) throw new Error((data && (data.message || data.error)) || res.statusText || ('HTTP ' + res.status));
  return data;
}

function renderMarkdown(text) {
  if (!text) return '';
  let r = text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  r = r.replace(/```mermaid\n([\s\S]*?)```/g, (_, c) => `<pre class="mermaid">${c.trim()}</pre>`);
  r = r.replace(/```(\w*)\n([\s\S]*?)```/g, (_, lang, c) => `<pre><code class="lang-${lang}">${c.replace(/\n$/, '')}</code></pre>`);
  r = r.replace(/^### (.*)$/gm, '<h3>$1</h3>');
  r = r.replace(/^## (.*)$/gm, '<h2>$1</h2>');
  r = r.replace(/^# (.*)$/gm, '<h1>$1</h1>');
  r = r.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>');
  r = r.replace(/`([^`]+)`/g, '<code>$1</code>');
  r = r.replace(/(?:^|\n)((?:- .+\n?)+)/g, (m) => '<ul>' + m.trim().split('\n').map(l => '<li>' + l.replace(/^- /, '') + '</li>').join('') + '</ul>');
  r = r.split(/\n\n+/).map(p => p.trim() ? '<p>' + p.replace(/\n/g, '<br>') + '</p>' : '').join('');
  return r;
}

async function loadWorkspace() {
  const d = await api('/api/workspace');
  state.workspace = d.workspace || d.location || '';
  $('#ws').textContent = 'Workspace: ' + state.workspace;
}

async function loadRuns() {
  const d = await api('/api/workflows/runs?limit=100');
  const runs = (d.runs || []).filter(r => r.workflowId === 'wf_idea_loop');
  state.runs = runs;
  const el = $('#runs');
  el.innerHTML = '<h2>Runs</h2>';
  if (runs.length === 0) { el.innerHTML += '<div class="muted">Keine Runs.</div>'; return; }
  for (const r of runs) {
    const div = document.createElement('div');
    div.className = 'run' + (state.selected && state.selected.runId === r.runId ? ' selected' : '');
    div.innerHTML = `<div class="id">${r.runId}</div><div class="meta">${r.status} · ${r.startedAt}</div>`;
    div.onclick = () => selectRun(r);
    el.appendChild(div);
  }
}

async function selectRun(run) {
  state.selected = run;
  await loadRuns();
  await loadDetail(run.runId);
}

async function loadDetail(runId) {
  const d = await api('/api/workflows/runs/' + encodeURIComponent(runId));
  state.detail = d;
  const snap = d;
  const input = tryParse(snap.input);
  const slug = (input && input.idea_slug) || '';
  const detail = $('#detail');
  detail.innerHTML = '';

  // Lagebild
  const card = document.createElement('div');
  card.className = 'card';
  let html = `<h2>Run ${snap.runId}</h2>`;
  html += `<div class="muted">Status: ${snap.status} · Node: ${snap.currentNodeId || '—'} · Round: ${snap.workflowState && snap.workflowState.human_round || '—'}</div>`;
  const su = snap.nodeOutputs && snap.nodeOutputs.state_updater;
  if (su && su.summary) html += `<h3>Lagebild</h3><p>${escape(su.summary)}</p>`;
  const crit = snap.nodeOutputs && snap.nodeOutputs.critic;
  if (crit && crit.summary) html += `<h3>Kritiker</h3><p>${escape(crit.summary)}</p>`;
  if (crit && crit.recommendation) html += `<div class="muted">Empfehlung: ${escape(crit.recommendation)}</div>`;
  if (crit && Array.isArray(crit.top_risks)) html += `<ul>${crit.top_risks.map(r => '<li>' + escape(r) + '</li>').join('')}</ul>`;
  detail.appendChild(Object.assign(document.createElement('div'), { className: 'card', innerHTML: html }));

  // Files
  if (slug) {
    try {
      const files = await api('/api/files?path=' + encodeURIComponent('ideas/active/' + slug));
      const list = Array.isArray(files.data) ? files.data : [];
      const mdFiles = list.filter(f => !f.isDirectory && f.name.endsWith('.md'));
      for (const f of mdFiles) {
        const fc = await api('/api/file?path=' + encodeURIComponent(f.path || ('ideas/active/' + slug + '/' + f.name)));
        const content = (fc.data && fc.data.content) || '';
        const div = document.createElement('div');
        div.className = 'card file';
        div.innerHTML = `<h3>${f.name}</h3><div class="md">${renderMarkdown(content)}</div>`;
        detail.appendChild(div);
      }
    } catch (e) {
      const div = document.createElement('div');
      div.className = 'card';
      div.innerHTML = `<div class="muted">Dateien nicht lesbar: ${escape(e.message)}</div>`;
      detail.appendChild(div);
    }
  }

  // Gate form (only when paused)
  if (snap.status === 'PAUSED') {
    const form = document.createElement('div');
    form.className = 'card';
    form.innerHTML = `
      <h2>Human Gate — Runde ${snap.workflowState && snap.workflowState.human_round || '?'}</h2>
      <label>Anweisung an den Researcher
        <textarea id="instr" rows="6" placeholder="z. B. Prüfe, ob Teams < 10 Personen für X zahlen..."></textarea>
      </label>
      <div class="actions">
        <button class="success" data-action="NEXT">Nächste Runde</button>
        <button data-action="APPROVE">Freigeben</button>
        <button class="danger" data-action="STOP">Stoppen</button>
      </div>
    `;
    detail.appendChild(form);
    form.querySelectorAll('button[data-action]').forEach(b => {
      b.onclick = () => submitGate(snap, b.dataset.action, $('#instr').value);
    });
  }

  if (window.mermaid) { try { mermaid.run(); } catch (e) {} }
}

function tryParse(s) {
  if (!s) return null;
  try { return JSON.parse(s); } catch { return null; }
}

function escape(s) { return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;'); }

async function submitGate(snap, action, instruction) {
  const input = tryParse(snap.input) || {};
  const slug = input.idea_slug;
  const round = (snap.workflowState && snap.workflowState.human_round) || 1;
  const gate = { action, round: Number(round), instruction: instruction || '', notes: '' };
  // write round file number = current round (materialised by reader)
  const path = 'ideas/active/' + slug + '/human-gate.json';
  try {
    await api('/api/file', { method: 'POST', body: JSON.stringify({ path, content: JSON.stringify(gate, null, 2) }) });
    // The HITL node is a pause gate. A 'continue' decision resumes it; the
    // following human_gate_reader node reads the action/instruction from the
    // file and performs the actual routing.
    await api('/api/hitl/tasks/' + encodeURIComponent(snap.runId) + '/decision', {
      method: 'POST',
      body: JSON.stringify({ decision: 'continue', feedback: instruction || '' })
    });
    await pollRun(snap.runId);
  } catch (e) { alert('Fehler: ' + e.message); }
}

async function pollRun(runId) {
  for (let i = 0; i < 60; i++) {
    await new Promise(r => setTimeout(r, 2000));
    const d = await api('/api/workflows/runs/' + encodeURIComponent(runId));
    if (d.status !== 'RUNNING') {
      await loadRuns();
      await loadDetail(runId);
      return;
    }
  }
  alert('Timeout beim Warten auf den Run.');
}

function openNewIdeaModal() {
  const modal = document.createElement('div');
  modal.className = 'modal';
  modal.innerHTML = `
    <div class="box">
      <h2>Neue Idee</h2>
      <label>Slug (Ordnername) <input type="text" id="m_slug" placeholder="meine-idee" /></label>
      <label>Titel <input type="text" id="m_title" placeholder="Arbeitstitel" /></label>
      <label>Erste Anweisung an den Researcher <textarea id="m_instr" rows="4"></textarea></label>
      <div class="actions">
        <button class="success" id="m_start">Starten</button>
        <button class="secondary" id="m_cancel">Abbrechen</button>
      </div>
    </div>
  `;
  document.body.appendChild(modal);
  modal.querySelector('#m_cancel').onclick = () => modal.remove();
  modal.querySelector('#m_start').onclick = async () => {
    const slug = modal.querySelector('#m_slug').value.trim();
    const title = modal.querySelector('#m_title').value.trim();
    const instr = modal.querySelector('#m_instr').value.trim();
    if (!slug) { alert('Slug fehlt'); return; }
    try {
      const ws = state.workspace;
      const base = 'ideas/active/' + slug;
      const ideaState = `# Idea State: ${title || slug}\n\n- **Status:** Active\n- **Aktuelle Runde:** 0\n\n## 1. Rahmenbedingungen (Human-Constraints)\n- **Ausgangsimpuls:** ${title || slug}\n- **Ziel-Kontext / Markt:** \n- **Harte Grenzen (Zeit, Budget, Tech-Stack):** \n- **No-Gos / Ausschlüsse:** \n\n## 2. Aktuelles Arbeitsmodell (lebender Stand)\n- **Kernproblem:** (noch offen)\n- **Zielgruppe (ICP):** (noch offen)\n- **Lösungsansatz / MVP:** (noch offen)\n- **Offene Hauptrisiken:** (noch offen)\n\n## 3. Runden-Historie (Kurzindex)\n`;
      await api('/api/file', { method: 'POST', body: JSON.stringify({ path: base + '/idea-state.md', content: ideaState }) });
      const gate = { action: 'NEXT', round: 1, instruction: instr || 'Erste Recherche-Runde.', notes: '' };
      await api('/api/file', { method: 'POST', body: JSON.stringify({ path: base + '/human-gate.json', content: JSON.stringify(gate, null, 2) }) });
      const input = JSON.stringify({ idea_slug: slug, idea_title: title, workspace_path: ws + '/' + base, max_rounds: 30 });
      const res = await api('/api/workflows/wf_idea_loop/run', { method: 'POST', body: JSON.stringify({ input }) });
      modal.remove();
      await loadRuns();
      if (res.runId) await loadDetail(res.runId);
    } catch (e) { alert('Fehler: ' + e.message); }
  };
}

$('#user').addEventListener('change', e => { state.user = e.target.value; loadRuns(); });
$('#reload').onclick = () => { loadWorkspace(); loadRuns(); };
$('#newIdea').onclick = openNewIdeaModal;

(async () => {
  await loadWorkspace();
  await loadRuns();
})();
