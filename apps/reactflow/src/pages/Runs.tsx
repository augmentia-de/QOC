import { apiFetch } from '../../shared/auth'
import { openSse } from '../../shared/sse'
import { useEffect, useRef, useState } from 'react';
import { useIsMobile } from '../hooks/useMediaQuery';
import { useUiMode } from '../uiMode';

interface Run { runId: string; sessionId: string; workflowId: string; workflowName?: string; status: string; currentNodeId: string; startedAt: string; updatedAt: string; error?: string; active?: boolean; resumable?: boolean; nodeSessions?: Record<string, string>; nodeOutputs?: Record<string, any>; }

type RunKind = 'workflow' | 'agent' | 'subworkflow';

interface RunEntry {
  kind: RunKind;
  id: string;
  parentId?: string;
  nodeId?: string;
  label: string;
  name: string;
  timestamp: string;
  sessionId?: string;
  runId?: string;
}

export default function Runs() {
  const [runs, setRuns] = useState<Run[]>([]);
  const [loading, setLoading] = useState(true);
  const [selected, setSelected] = useState<string | null>(null);
  const [selectedEntry, setSelectedEntry] = useState<RunEntry | null>(null);
  const [detail, setDetail] = useState<any>(null);
  const [autoRefresh, setAutoRefresh] = useState(true);
  const [streamEvents, setStreamEvents] = useState<any[]>([]);
  const [resumingRunId, setResumingRunId] = useState<string | null>(null);
  const [showAgentRuns, setShowAgentRuns] = useState(false);
  const [showLeftPanel, setShowLeftPanel] = useState(true);
  const isMobile = useIsMobile();
  const { isExpert } = useUiMode();
  const [details, setDetails] = useState<Record<string, any>>({});
  const [pendingQuestions, setPendingQuestions] = useState<Record<string, any>>({});
  const [detailQuestion, setDetailQuestion] = useState<any>(null);
  const [detailAnswer, setDetailAnswer] = useState('');
  const [detailSelected, setDetailSelected] = useState<string[]>([]);
  const [streaming, setStreaming] = useState(false);
  const [notice, setNotice] = useState<{ kind: 'info' | 'error'; text: string } | null>(null);
  const streamRef = useRef<{ close: () => void } | null>(null);

  // Info notices fade out on their own; errors stay until the next action.
  useEffect(() => {
    if (!notice || notice.kind !== 'info') return;
    const timer = window.setTimeout(() => setNotice(null), 5000);
    return () => window.clearTimeout(timer);
  }, [notice]);

  const safeJson = async (res: Response) => {
    const text = await res.text();
    if (!text) return {};
    try { return JSON.parse(text); } catch { return {}; }
  };

  const load = async () => {
    setLoading(true);
    try {
      const res = await apiFetch('/api/workflows/runs?limit=50', { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
      const data = await safeJson(res);
      setRuns(Array.isArray(data.runs) ? data.runs : []);
      try {
        const qRes = await apiFetch('/api/questions', { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
        const qData = await safeJson(qRes);
        const list = Array.isArray(qData.data) ? qData.data : [];
        const map: Record<string, any> = {};
        for (const q of list) { if (q.sessionId) map[q.sessionId] = q; }
        setPendingQuestions(map);
      } catch { /* ignore */ }
    } catch (e) { console.error(e); setRuns([]); }
    finally { setLoading(false); }
  };

  useEffect(() => { load(); }, []);
  useEffect(() => {
    if (!autoRefresh) return;
    let t: ReturnType<typeof setInterval> | null = null;
    const start = () => { if (t === null && document.visibilityState === 'visible') t = setInterval(load, 5000); };
    const stop = () => { if (t !== null) { clearInterval(t); t = null; } };
    const onVis = () => { if (document.visibilityState === 'visible') { load(); start(); } else stop(); };
    start();
    document.addEventListener('visibilitychange', onVis);
    return () => { stop(); document.removeEventListener('visibilitychange', onVis); };
  }, [autoRefresh]);
  useEffect(() => () => streamRef.current?.close(), []);

  useEffect(() => {
    if (!showAgentRuns) return;
    let cancelled = false;
    const fetchDetails = async () => {
      const map: Record<string, any> = { ...details };
      await Promise.all(runs.map(async (r) => {
        if (map[r.runId]) return;
        try {
          const res = await apiFetch(`/api/workflows/runs/${encodeURIComponent(r.runId)}`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
          const data = await safeJson(res);
          if (!cancelled) map[r.runId] = data;
        } catch { /* ignore */ }
      }));
      if (!cancelled) setDetails(map);
    };
    fetchDetails();
    return () => { cancelled = true; };
  }, [showAgentRuns, runs]);

  const showEntryDetail = async (entry: RunEntry) => {
    if (isMobile) setShowLeftPanel(false);
    setSelected(entry.id);
    setSelectedEntry(entry);
    setDetailQuestion(null);
    setDetailAnswer('');
    setDetailSelected([]);
    setStreamEvents([]);
    try {
      if (entry.kind === 'agent') {
        const sid = entry.sessionId || entry.id;
        const res = await apiFetch(`/api/session/${encodeURIComponent(sid)}`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
        const data = await safeJson(res);
        setDetail({ kind: 'agent', sessionId: sid, ...data });
        try {
          const qRes = await apiFetch(`/api/session/${encodeURIComponent(sid)}/question`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
          const qData = await safeJson(qRes);
          if (qData && qData.id) setDetailQuestion(qData);
        } catch { /* ignore */ }
      } else {
        const rid = entry.runId || entry.id;
        const res = await apiFetch(`/api/workflows/runs/${encodeURIComponent(rid)}`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
        const data = await safeJson(res);
        setDetail({ kind: entry.kind, ...data });
        const sid = (data as any)?.sessionId;
        if (sid) {
          try {
            const qRes = await apiFetch(`/api/session/${encodeURIComponent(sid)}/question`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
            const qData = await safeJson(qRes);
            if (qData && qData.id) setDetailQuestion(qData);
          } catch { /* ignore */ }
        }
      }
    } catch (e) { console.error(e); setDetail(null); }
  };

  const showDetail = (runId: string) => {
    const run = runs.find((r) => r.runId === runId);
    if (!run) return;
    if (isMobile) setShowLeftPanel(false);
    showEntryDetail({ kind: 'workflow', id: run.runId, runId: run.runId, label: run.workflowName || run.workflowId, name: run.workflowName || run.workflowId, timestamp: run.startedAt, sessionId: run.sessionId });
  };

  const startStream = (entry?: RunEntry | null) => {
    const e = entry || selectedEntry;
    const sid = e?.sessionId || (detail as any)?.sessionId;
    if (!sid) return;
    streamRef.current?.close();
    setStreamEvents([]); setStreaming(true);
    const conn = openSse(`/api/event?session=${encodeURIComponent(sid)}`, {
      onEvent: (ev) => { try { setStreamEvents((p) => [...p, ev]); } catch { setStreamEvents((p) => [...p, { raw: ev }]); } },
      onError: () => { setStreaming(false); },
    });
    streamRef.current = conn;
    return;
  };
  const stopStream = () => { streamRef.current?.close(); streamRef.current = null; setStreaming(false); };

  const terminateRun = async (runId: string, sessionId?: string) => {
    if (!runId) return;
    if (!window.confirm(`Run ${runId} wirklich beenden?`)) return;
    const headers = { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') };
    try {
      const res = await apiFetch(`/api/workflows/runs/${encodeURIComponent(runId)}/terminate`, { method: 'POST', headers });
      if (!res.ok && sessionId) {
        // Backward-compatible fallback for older servers without the
        // workflow-level terminate endpoint.
        await apiFetch(`/api/session/${encodeURIComponent(sessionId)}/interrupt`, { method: 'POST', headers });
      }
      load();
    } catch (e) { console.error(e); setNotice({ kind: 'error', text: 'Beenden fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e)) }); }
  };

  const terminate = (run: Run) => terminateRun(run.runId, run.sessionId);

  const stopSession = async (sessionId: string) => {
    if (!sessionId) return;
    if (!window.confirm(`Session ${sessionId} wirklich stoppen?`)) return;
    try {
      await apiFetch(`/api/session/${encodeURIComponent(sessionId)}/interrupt`, {
        method: 'POST',
        headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') },
      });
      load();
    } catch (e) { console.error(e); setNotice({ kind: 'error', text: 'Stoppen fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e)) }); }
  };

  const resumeRun = async (run: Run) => {
    if (run.status === 'PAUSED') {
      // A paused workflow needs an explicit human decision. The HITL inbox
      // knows the paused node, its title and the supported decisions.
      window.location.href = '/hitl';
      return;
    }
    if (resumingRunId === run.runId) return;
    setResumingRunId(run.runId);
    try {
      const res = await apiFetch(`/api/workflows/runs/${encodeURIComponent(run.runId)}/resume`, { method: 'POST', headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
      const data = await safeJson(res);
      if (!res.ok) throw new Error(data.error || 'Resume fehlgeschlagen');
      setNotice({ kind: 'info', text: 'Run fortgesetzt: ' + (data.result || 'OK') });
      load();
      if (selected === run.runId) showDetail(run.runId);
    } catch (e) { console.error(e); setNotice({ kind: 'error', text: 'Resume fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e)) }); }
    finally { setResumingRunId(null); }
  };

  const statusColor = (s: string, waiting?: boolean) => (waiting || s === 'PAUSED' || s === 'AWAITING_INPUT') ? '#f0ad4e' : (s === 'COMPLETED' ? '#5cb85c' : s === 'RUNNING' ? '#5bc0de' : s === 'FAILED' ? '#d9534f' : (s === 'TERMINATED' || s === 'CANCELLED') ? '#7f8c8d' : '#999');

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 12 }}>Runs</h1>
      {notice ? (
        <div style={{ padding: 10, marginBottom: 12, borderRadius: 4, background: notice.kind === 'error' ? '#3a1f1f' : '#12240f', border: '1px solid ' + (notice.kind === 'error' ? '#8b3a3a' : '#1f3a2a'), color: notice.kind === 'error' ? '#ffb4b4' : '#7ee787', fontSize: 12 }}>
          {notice.text}
        </div>
      ) : null}
      <div style={{ marginBottom: 12 }}>
        <button onClick={load} disabled={loading} style={{ padding: '6px 12px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, fontSize: 12, opacity: loading ? 0.5 : 1, cursor: loading ? 'not-allowed' : 'pointer' }}>Aktualisieren</button>
        <button onClick={() => setAutoRefresh(!autoRefresh)} style={{ padding: '6px 12px', background: autoRefresh ? '#27ae60' : '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 12, marginLeft: 8 }}>Auto-Refresh: {autoRefresh ? 'AN' : 'AUS'}</button>
        <label style={{ marginLeft: 12, fontSize: 12, color: '#d4d4d4', display: 'inline-flex', alignItems: 'center', gap: 6 }}>
          <input type="checkbox" checked={showAgentRuns} onChange={(e) => setShowAgentRuns(e.target.checked)} />
          Agent-Runs anzeigen
        </label>
      </div>
      {loading ? <p style={{ color: '#999' }}>Lade...</p> : runs.length === 0 ? <p style={{ color: '#999' }}>Keine Runs vorhanden.</p> : (
        <>
        {isMobile && (
          <div style={{ marginBottom: 8 }}>
            <button onClick={() => setShowLeftPanel((v) => !v)} style={{ padding: '4px 10px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>
              {showLeftPanel ? '✕ Schließen' : '☰ Liste'}
            </button>
          </div>
        )}
        <div style={{ display: 'flex', gap: 12, height: 'calc(100vh - 160px)', overflow: 'hidden' }}>
          {showLeftPanel && (
            <div style={{ flex: '0 0 25%', overflowY: 'auto', minWidth: 0, paddingRight: 4, display: 'grid', gap: 6, alignContent: 'start' }}>
            {runs.map((r) => {
              const detail = details[r.runId];
              const childEntries: RunEntry[] = [];
              if (showAgentRuns && detail) {
                const ns = detail.nodeSessions || {};
                for (const [node, sid] of Object.entries(ns)) {
                  childEntries.push({ kind: 'agent', id: String(sid), parentId: r.runId, nodeId: node, label: node, name: node, timestamp: r.startedAt, sessionId: String(sid) });
                }
                const no = detail.nodeOutputs || {};
                for (const [node, out] of Object.entries(no)) {
                  const o = out as any;
                  if (o && (o.runId || o.sessionId) && (o.subworkflow || o.workflowRef)) {
                    childEntries.push({ kind: 'subworkflow', id: String(o.runId || o.sessionId), parentId: r.runId, nodeId: node, label: o.subworkflow || o.workflowRef || node, name: o.subworkflow || o.workflowRef || node, timestamp: r.startedAt, sessionId: o.sessionId, runId: o.runId });
                  }
                }
              }
              const isSelected = selected === r.runId;
              return (
                <div key={r.runId} style={{ display: 'grid', gap: 4 }}>
                  <div onClick={() => showDetail(r.runId)} style={{ padding: 10, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', cursor: 'pointer', outline: isSelected ? '2px solid #337ab7' : 'none' }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                      <span style={{ fontSize: 13, fontWeight: 'bold', color: '#5bc0de' }} title={r.runId}>{r.workflowName || r.workflowId}</span>
                      <span style={{ fontSize: 12, fontWeight: 'bold', color: statusColor(r.status, !!pendingQuestions[r.sessionId]) }}>{pendingQuestions[r.sessionId] ? 'WAITING' : r.status}</span>
                    </div>
                    <div style={{ fontSize: 10, color: '#888', marginTop: 2, fontFamily: 'monospace' }}>{r.currentNodeId || '—'}</div>
                    <div style={{ fontSize: 10, color: '#666', marginTop: 2 }}>{new Date(r.startedAt).toLocaleString()}</div>
                    {(r.status === 'RUNNING' || r.status === 'PAUSED' || r.active) && <button onClick={(e) => { e.stopPropagation(); terminate(r); }} style={{ padding: '4px 8px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11, marginTop: 6 }}>Terminate</button>}
                    {r.resumable && r.status !== 'TERMINATED' && r.status !== 'CANCELLED' && <button onClick={(e) => { e.stopPropagation(); resumeRun(r); }} disabled={resumingRunId === r.runId} style={{ padding: '4px 8px', background: '#f0ad4e', color: '#000', border: 'none', borderRadius: 4, cursor: resumingRunId === r.runId ? 'not-allowed' : 'pointer', opacity: resumingRunId === r.runId ? 0.6 : 1, fontSize: 11, marginTop: 6, marginLeft: 6 }}>{resumingRunId === r.runId ? 'Resume…' : 'Resume'}</button>}
                  </div>
                  {showAgentRuns && childEntries.length > 0 && (
                    <div style={{ paddingLeft: 12, display: 'grid', gap: 4 }}>
                      {childEntries.map((ce) => (
                        <div key={ce.kind + ':' + ce.id + ':' + (ce.nodeId || '')} onClick={() => showEntryDetail(ce)} style={{ padding: 8, background: '#161616', borderRadius: 4, border: '1px solid #2a2a2a', cursor: 'pointer', outline: selected === ce.id ? '2px solid #337ab7' : 'none' }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                            <span style={{ fontSize: 11, color: ce.kind === 'agent' ? '#9ecbff' : '#c9a0ff' }}>{ce.kind === 'agent' ? 'Agent' : 'Subworkflow'}: {ce.name}</span>
                            <span style={{ fontSize: 9, color: '#555' }}>{ce.nodeId}</span>
                          </div>
                          <div style={{ fontSize: 9, color: '#555', marginTop: 2, fontFamily: 'monospace' }} title={ce.sessionId || ce.runId}>{(ce.sessionId || ce.runId || '').slice(0, 12)}…</div>
                          <div style={{ fontSize: 9, color: '#444', marginTop: 2 }}>{new Date(ce.timestamp).toLocaleString()}</div>
                          <div style={{ marginTop: 4 }}>
                            {ce.kind === 'subworkflow' && ce.runId && (
                              <button onClick={(e) => { e.stopPropagation(); terminateRun(ce.runId!, ce.sessionId); }} style={{ padding: '3px 7px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 10 }}>Terminate</button>
                            )}
                            {ce.kind === 'agent' && ce.sessionId && (
                              <button onClick={(e) => { e.stopPropagation(); stopSession(ce.sessionId!); }} style={{ padding: '3px 7px', background: '#7f8c8d', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 10 }}>Stop</button>
                            )}
                          </div>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
          )}
          <div style={{ flex: showLeftPanel ? '0 0 75%' : '1 1 100%', overflowY: 'auto', minWidth: 0, paddingLeft: 4 }}>
            {detail ? (
              <div style={{ background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', padding: 12 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
                  <h3 style={{ fontSize: 14, color: '#5bc0de' }}>Detail</h3>
                  {isExpert ? (streaming
                    ? <button onClick={stopStream} style={{ padding: '4px 8px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Stop Stream</button>
                    : <button onClick={() => startStream()} disabled={!(selectedEntry?.sessionId || detail?.sessionId)} style={{ padding: '4px 8px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11, opacity: (selectedEntry?.sessionId || detail?.sessionId) ? 1 : 0.5 }}>Live Stream</button>) : null}
                  {(detail.status === 'RUNNING' || detail.status === 'PAUSED') && <button onClick={() => terminateRun(detail.runId || detail.sessionId || selectedEntry?.runId, detail.sessionId)} style={{ padding: '4px 8px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11, marginLeft: 6 }}>Terminate</button>}
                  {detail.resumable && detail.status !== 'TERMINATED' && detail.status !== 'CANCELLED' && <button onClick={() => resumeRun(detail as any)} disabled={resumingRunId === (detail.runId || detail.sessionId)} style={{ padding: '4px 8px', background: '#f0ad4e', color: '#000', border: 'none', borderRadius: 4, cursor: resumingRunId === (detail.runId || detail.sessionId) ? 'not-allowed' : 'pointer', opacity: resumingRunId === (detail.runId || detail.sessionId) ? 0.6 : 1, fontSize: 11, marginLeft: 6 }}>{resumingRunId === (detail.runId || detail.sessionId) ? 'Resume…' : 'Resume'}</button>}
                </div>
                <div style={{ marginBottom: 8, fontSize: 11 }}>
                  <div><strong style={{ color: '#5bc0de' }}>Typ:</strong> {selectedEntry?.kind || 'workflow'}</div>
                  <div><strong style={{ color: '#5bc0de' }}>Name:</strong> {selectedEntry?.name || detail.workflowName || detail.workflowId || detail.id || '—'}</div>
                  <div><strong style={{ color: '#5bc0de' }}>Status:</strong> <span style={{ color: statusColor(detail.status || '—'), fontWeight: 'bold' }}>{detailQuestion?.id ? 'wartet auf Antwort' : (detail.status || '—')}</span></div>
                  <div><strong style={{ color: '#5bc0de' }}>Ergebnis:</strong> {String(detail.workflowState?.lastResult ?? detail.nodeOutputs?.[detail.currentNodeId] ?? detail.result ?? '—')}</div>
                  <div><strong style={{ color: '#5bc0de' }}>Aktueller Node:</strong> {detail.currentNodeId || '—'}</div>
                  {isExpert ? (
                    <>
                      <div>{(detail.sessionId || selectedEntry?.sessionId) && <span style={{ fontSize: 10, color: '#666', fontFamily: 'monospace' }}>Session: {detail.sessionId || selectedEntry?.sessionId}</span>}</div>
                      <div>{detail.startedAt ? <span style={{ fontSize: 10, color: '#666' }}>Gestartet: {new Date(detail.startedAt).toLocaleString()}</span> : null}</div>
                    </>
                  ) : null}
                </div>
                {detailQuestion?.id && (
                  <div style={{ marginBottom: 8, padding: 8, border: '1px solid #333', borderRadius: 4, background: '#161616' }}>
                    <div style={{ color: '#5bc0de', fontSize: 11, marginBottom: 4 }}>Offene Frage</div>
                    {(detailQuestion.questions || []).map((entry: any, index: number) => (
                      <div key={index} style={{ marginBottom: 6 }}>
                        <div style={{ fontSize: 11, marginBottom: 4 }}>{entry.question}</div>
                        {entry.options?.map((opt: any) => (
                          <label key={opt.label} style={{ display: 'block', fontSize: 11, margin: '2px 0' }}>
                            <input type={entry.multiple ? 'checkbox' : 'radio'} name={'detail_' + detailQuestion.id + '_' + index} value={opt.label}
                              checked={detailSelected.includes(opt.label)}
                              onChange={(e) => {
                                const cur = detailSelected;
                                if (entry.multiple) setDetailSelected(e.target.checked ? [...cur, opt.label] : cur.filter((v: string) => v !== opt.label));
                                else setDetailSelected([opt.label]);
                              }} style={{ marginRight: 4 }} />
                            {opt.label}{opt.description ? ' – ' + opt.description : ''}
                          </label>
                        ))}
                        <textarea value={detailAnswer} onChange={(e) => setDetailAnswer(e.target.value)} placeholder="Antwort (optional)…" rows={2}
                          style={{ width: '100%', marginTop: 4, background: '#0b0d12', color: '#d4d4d4', border: '1px solid #333', borderRadius: 4, padding: 4, fontSize: 11 }} />
                      </div>
                    ))}
                    <button onClick={async () => {
                      try {
                        await apiFetch(`/api/session/${encodeURIComponent(detail.sessionId)}/question/${encodeURIComponent(detailQuestion.id)}/reply`, { method: 'POST', headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev'), 'Content-Type': 'application/json' }, body: JSON.stringify({ selected: detailSelected, text: detailAnswer }) });
                        setDetailQuestion(null);
                        load();
                      } catch (e) { console.error(e); }
                    }} style={{ padding: '4px 8px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Antworten</button>
                  </div>
                )}
                {isExpert ? (
                  <pre style={{ fontSize: 11, color: '#5cb85c', overflow: 'auto', maxHeight: 450, background: '#161616', padding: 8, borderRadius: 4, whiteSpace: 'pre-wrap', wordBreak: 'break-word', overflowWrap: 'anywhere', maxWidth: '100%', boxSizing: 'border-box' }}>{JSON.stringify(detail, null, 2)}</pre>
                ) : null}
                {isExpert && streamEvents.length > 0 && (
                  <div style={{ marginTop: 8 }}>
                    <h4 style={{ fontSize: 12, color: '#5bc0de', marginBottom: 4 }}>Live Events ({streamEvents.length})</h4>
                    <div style={{ maxHeight: 450, overflow: 'auto', fontSize: 11, fontFamily: 'monospace', whiteSpace: 'pre-wrap', wordBreak: 'break-word', overflowWrap: 'anywhere' }}>
                      {streamEvents.map((ev, i) => <div key={i} style={{ color: '#d4d4d4', whiteSpace: 'pre-wrap', wordBreak: 'break-word', overflowWrap: 'anywhere', marginBottom: 2 }}>{JSON.stringify(ev)}</div>)}
                    </div>
                  </div>
                )}
              </div>
            ) : <p style={{ color: '#999' }}>Select a run for details.</p>}
          </div>
        </div>
        </>
      )}
    </div>
  );
}