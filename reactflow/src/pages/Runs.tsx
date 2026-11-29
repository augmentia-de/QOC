import { useEffect, useRef, useState } from 'react';

interface Run { runId: string; sessionId: string; workflowId: string; workflowName?: string; status: string; currentNodeId: string; startedAt: string; updatedAt: string; error?: string; active?: boolean; resumable?: boolean; }

export default function Runs() {
  const [runs, setRuns] = useState<Run[]>([]);
  const [loading, setLoading] = useState(true);
  const [selected, setSelected] = useState<string | null>(null);
  const [detail, setDetail] = useState<Run | null>(null);
  const [autoRefresh, setAutoRefresh] = useState(false);
  const [streamEvents, setStreamEvents] = useState<any[]>([]);
  const [showAgentRuns, setShowAgentRuns] = useState(false);
  const [details, setDetails] = useState<Record<string, any>>({});
  const [pendingQuestions, setPendingQuestions] = useState<Record<string, any>>({});
  const [detailQuestion, setDetailQuestion] = useState<any>(null);
  const [detailAnswer, setDetailAnswer] = useState('');
  const [detailSelected, setDetailSelected] = useState<string[]>([]);
  const [streaming, setStreaming] = useState(false);
  const streamRef = useRef<EventSource | null>(null);

  const safeJson = async (res: Response) => {
    const text = await res.text();
    if (!text) return {};
    try { return JSON.parse(text); } catch { return {}; }
  };

  const load = async () => {
    setLoading(true);
    try {
      const res = await fetch('/api/workflows/runs?limit=50', { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
      const data = await safeJson(res);
      setRuns(Array.isArray(data.runs) ? data.runs : []);
      try {
        const qRes = await fetch('/api/questions', { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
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
    const start = () => { if (t === null && document.visibilityState === 'visible') t = setInterval(load, 3000); };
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
          const res = await fetch(`/api/workflows/runs/${encodeURIComponent(r.runId)}`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
          const data = await safeJson(res);
          if (!cancelled) map[r.runId] = data;
        } catch { /* ignore */ }
      }));
      if (!cancelled) setDetails(map);
    };
    fetchDetails();
    return () => { cancelled = true; };
  }, [showAgentRuns, runs]);

  const showDetail = async (runId: string) => {
    setSelected(runId);
    try {
      const res = await fetch(`/api/workflows/runs/${encodeURIComponent(runId)}`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
      const data = await safeJson(res);
      setDetail(data as Run);
      setDetailQuestion(null);
      setDetailAnswer('');
      setDetailSelected([]);
      const sid = (data as any)?.sessionId;
      if (sid) {
        try {
          const qRes = await fetch(`/api/session/${encodeURIComponent(sid)}/question`, { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
          const qData = await safeJson(qRes);
          if (qData && qData.id) setDetailQuestion(qData);
        } catch { /* ignore */ }
      }
    } catch (e) { console.error(e); setDetail(null); }
  };

  const startStream = (run: Run) => {
    streamRef.current?.close();
    setStreamEvents([]); setStreaming(true);
    const es = new EventSource(`/api/event?session=${encodeURIComponent(run.sessionId)}`);
    streamRef.current = es;
    es.onmessage = (ev) => { try { setStreamEvents((p) => [...p, JSON.parse(ev.data)]); } catch { setStreamEvents((p) => [...p, { raw: ev.data }]); } };
    es.onerror = () => { es.close(); setStreaming(false); };
  };
  const stopStream = () => { streamRef.current?.close(); streamRef.current = null; setStreaming(false); };

  const terminate = async (run: Run) => {
    if (!window.confirm(`Run ${run.runId} wirklich beenden?`)) return;
    try {
      await fetch(`/api/session/${encodeURIComponent(run.sessionId)}/interrupt`, { method: 'POST', headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
      load();
    } catch (e) { console.error(e); alert('Beenden fehlgeschlagen'); }
  };

  const resumeRun = async (run: Run) => {
    try {
      const res = await fetch(`/api/workflows/runs/${encodeURIComponent(run.runId)}/resume`, { method: 'POST', headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
      const data = await safeJson(res);
      if (!res.ok) throw new Error(data.error || 'Resume fehlgeschlagen');
      alert('Run fortgesetzt: ' + (data.result || 'OK'));
      load();
      if (selected === run.runId) showDetail(run.runId);
    } catch (e) { console.error(e); alert('Resume fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e))); }
  };

  const statusColor = (s: string, waiting?: boolean) => (waiting || s === 'PAUSED' || s === 'AWAITING_INPUT') ? '#f0ad4e' : (s === 'COMPLETED' ? '#5cb85c' : s === 'RUNNING' ? '#5bc0de' : s === 'FAILED' ? '#d9534f' : '#999');

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 12 }}>Runs</h1>
      <div style={{ marginBottom: 12 }}>
        <button onClick={load} disabled={loading} style={{ padding: '6px 12px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, fontSize: 12, opacity: loading ? 0.5 : 1, cursor: loading ? 'not-allowed' : 'pointer' }}>Aktualisieren</button>
        <button onClick={() => setAutoRefresh(!autoRefresh)} style={{ padding: '6px 12px', background: autoRefresh ? '#27ae60' : '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 12, marginLeft: 8 }}>Auto-Refresh: {autoRefresh ? 'AN' : 'AUS'}</button>
        <label style={{ marginLeft: 12, fontSize: 12, color: '#d4d4d4', display: 'inline-flex', alignItems: 'center', gap: 6 }}>
          <input type="checkbox" checked={showAgentRuns} onChange={(e) => setShowAgentRuns(e.target.checked)} />
          Agent-Runs anzeigen
        </label>
      </div>
      {loading ? <p style={{ color: '#999' }}>Lade...</p> : runs.length === 0 ? <p style={{ color: '#999' }}>Keine Runs vorhanden.</p> : (
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
          <div style={{ display: 'grid', gap: 6 }}>
            {runs.map((r) => (
              <div key={r.runId} onClick={() => showDetail(r.runId)} style={{ padding: 10, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', cursor: 'pointer', outline: selected === r.runId ? '2px solid #337ab7' : 'none' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                  <span style={{ fontFamily: 'monospace', fontSize: 12, color: '#5bc0de' }}>{r.runId}</span>
                  <span style={{ fontSize: 12, fontWeight: 'bold', color: statusColor(r.status, !!pendingQuestions[r.sessionId]) }}>{pendingQuestions[r.sessionId] ? 'WAITING' : r.status}</span>
                </div>
                <div style={{ fontSize: 11, color: '#999', marginTop: 4 }}>{r.workflowName || r.workflowId} · {r.currentNodeId || '—'} · {r.startedAt}</div>
                {(r.status === 'RUNNING' || r.active) && <button onClick={(e) => { e.stopPropagation(); terminate(r); }} style={{ padding: '4px 8px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11, marginTop: 6 }}>Terminate</button>}
                {r.resumable && <button onClick={(e) => { e.stopPropagation(); resumeRun(r); }} style={{ padding: '4px 8px', background: '#f0ad4e', color: '#000', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11, marginTop: 6, marginLeft: 6 }}>Resume</button>}
                {showAgentRuns && details[r.runId]?.nodeSessions && Object.keys(details[r.runId].nodeSessions).length > 0 && (
                  <div style={{ marginTop: 6, paddingLeft: 8, borderLeft: '2px solid #333' }}>
                    <div style={{ fontSize: 10, color: '#5bc0de', marginBottom: 2 }}>Agent-Sessions</div>
                    {Object.entries(details[r.runId].nodeSessions).map(([node, sid]) => (
                      <div key={node} style={{ fontSize: 10, color: '#999', fontFamily: 'monospace' }}>{node}: {String(sid)}</div>
                    ))}
                  </div>
                )}
              </div>
            ))}
          </div>
          <div>
            {detail ? (
              <div style={{ background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', padding: 12 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
                  <h3 style={{ fontSize: 14, color: '#5bc0de' }}>Detail</h3>
                  {streaming ? <button onClick={stopStream} style={{ padding: '4px 8px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Stop Stream</button> : <button onClick={() => startStream(detail)} disabled={!detail.sessionId} style={{ padding: '4px 8px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11, opacity: detail.sessionId ? 1 : 0.5 }}>Live Stream</button>}
                  {detail.resumable && <button onClick={() => resumeRun(detail as any)} style={{ padding: '4px 8px', background: '#f0ad4e', color: '#000', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11, marginLeft: 6 }}>Resume</button>}
                </div>
                <div style={{ marginBottom: 8, fontSize: 11 }}>
                  <div><strong style={{ color: '#5bc0de' }}>Name:</strong> {detail.workflowName || detail.workflowId}</div>
                  <div><strong style={{ color: '#5bc0de' }}>Status:</strong> {detailQuestion?.id ? 'WAITING (question)' : detail.status}</div>
                  <div><strong style={{ color: '#5bc0de' }}>Ergebnis:</strong> {String((detail as any).workflowState?.lastResult ?? (detail as any).nodeOutputs?.[(detail as any).currentNodeId] ?? '—')}</div>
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
                        await fetch(`/api/session/${encodeURIComponent(detail.sessionId)}/question/${encodeURIComponent(detailQuestion.id)}/reply`, { method: 'POST', headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev'), 'Content-Type': 'application/json' }, body: JSON.stringify({ selected: detailSelected, text: detailAnswer }) });
                        setDetailQuestion(null);
                        load();
                      } catch (e) { console.error(e); }
                    }} style={{ padding: '4px 8px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Antworten</button>
                  </div>
                )}
                <pre style={{ fontSize: 11, color: '#5cb85c', overflow: 'auto', maxHeight: 300, background: '#161616', padding: 8, borderRadius: 4 }}>{JSON.stringify(detail, null, 2)}</pre>
                {streamEvents.length > 0 && (
                  <div style={{ marginTop: 8 }}>
                    <h4 style={{ fontSize: 12, color: '#5bc0de', marginBottom: 4 }}>Live Events ({streamEvents.length})</h4>
                    <div style={{ maxHeight: 180, overflow: 'auto', fontSize: 11, fontFamily: 'monospace' }}>
                      {streamEvents.map((ev, i) => <div key={i} style={{ color: '#d4d4d4' }}><span style={{ color: '#5bc0de' }}>{ev.type || ev.eventType || 'event'}</span> {JSON.stringify(ev)}</div>)}
                    </div>
                  </div>
                )}
              </div>
            ) : <p style={{ color: '#999' }}>Select a run for details.</p>}
          </div>
        </div>
      )}
    </div>
  );
}