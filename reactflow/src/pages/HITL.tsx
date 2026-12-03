import { useEffect, useState } from 'react';
import { HITL_TASKS_CHANGED_EVENT } from '../hooks/useHitlTaskCount.ts';

interface HitlTask {
  taskId: string;
  runId: string;
  sessionId: string;
  workflowId: string;
  workflowName: string;
  status: string;
  nodeId: string;
  title: string;
  assignee: string;
  input: string;
  startedAt: string;
  updatedAt: string;
  resumeCount: number;
  pending?: unknown;
}

interface Run {
  runId: string;
  sessionId: string;
  workflowId: string;
  status: string;
  startedAt: string;
}

interface Permission {
  id: string;
  sessionId: string;
  action: string;
  resources: string[];
  message?: string;
}

type Tab = 'workflow' | 'permissions';

function userHeaders() {
  return { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') };
}

function jsonHeaders() {
  return { ...userHeaders(), 'Content-Type': 'application/json' };
}

async function readJson(res: Response) {
  const text = await res.text();
  return text ? JSON.parse(text) : {};
}

export default function HITL() {
  const [tab, setTab] = useState<Tab>('workflow');

  const [tasks, setTasks] = useState<HitlTask[]>([]);
  const [tasksLoading, setTasksLoading] = useState(true);
  const [selectedTask, setSelectedTask] = useState<HitlTask | null>(null);
  const [feedback, setFeedback] = useState('');
  const [busy, setBusy] = useState(false);

  const [runs, setRuns] = useState<Run[]>([]);
  const [selected, setSelected] = useState<Run | null>(null);
  const [pending, setPending] = useState<Permission[]>([]);
  const [loadingPending, setLoadingPending] = useState(false);

  const loadTasks = async () => {
    setTasksLoading(true);
    try {
      const res = await fetch('/api/hitl/tasks?limit=100', { headers: userHeaders() });
      const data = await readJson(res);
      if (!res.ok) throw new Error(data.error || 'HITL tasks konnten nicht geladen werden');
      setTasks(Array.isArray(data.tasks) ? data.tasks : []);
    } catch (e) {
      console.error(e);
      setTasks([]);
    } finally {
      setTasksLoading(false);
    }
  };

  const loadRuns = async () => {
    try {
      const res = await fetch('/api/workflows/runs?limit=50', { headers: userHeaders() });
      const data = await readJson(res);
      setRuns(Array.isArray(data.runs) ? data.runs : []);
    } catch (e) {
      console.error(e);
      setRuns([]);
    }
  };

  useEffect(() => {
    loadTasks();
    loadRuns();
  }, []);

  const decideTask = async (decision: string) => {
    if (!selectedTask) return;
    setBusy(true);
    try {
      const res = await fetch(`/api/hitl/tasks/${encodeURIComponent(selectedTask.runId)}/decision`, {
        method: 'POST',
        headers: jsonHeaders(),
        body: JSON.stringify({ decision, feedback }),
      });
      const data = await readJson(res);
      if (!res.ok) throw new Error(data.error || 'Entscheidung fehlgeschlagen');
      setSelectedTask(null);
      setFeedback('');
      await loadTasks();
      await loadRuns();
      window.dispatchEvent(new Event(HITL_TASKS_CHANGED_EVENT));
    } catch (e) {
      console.error(e);
      alert(e instanceof Error ? e.message : 'Entscheidung fehlgeschlagen');
    } finally {
      setBusy(false);
    }
  };

  const loadPending = async (run: Run) => {
    setSelected(run);
    setPending([]);
    if (!run.sessionId) return;
    setLoadingPending(true);
    try {
      const res = await fetch(
        `/api/session/${encodeURIComponent(run.sessionId)}/permission?includeChildren=true`,
        { headers: userHeaders() },
      );
      const data = await readJson(res);
      setPending(Array.isArray(data.data) ? data.data : (Array.isArray(data) ? data : []));
    } catch (e) {
      console.error(e);
      setPending([]);
    } finally {
      setLoadingPending(false);
    }
  };

  const decidePermission = async (perm: Permission, approved: boolean) => {
    try {
      await fetch(
        `/api/session/${encodeURIComponent(perm.sessionId)}/permission/${encodeURIComponent(perm.id)}/reply`,
        {
          method: 'POST',
          headers: jsonHeaders(),
          body: JSON.stringify({ reply: approved ? 'ONCE' : 'REJECT' }),
        },
      );
      if (selected) await loadPending(selected);
      await loadRuns();
    } catch (e) {
      console.error(e);
      alert('Entscheidung fehlgeschlagen');
    }
  };

  const btn = (bg: string, disabled = false) => ({
    padding: '5px 11px',
    background: disabled ? '#333' : bg,
    color: disabled ? '#777' : '#fff',
    border: 'none',
    borderRadius: 4,
    cursor: disabled ? 'not-allowed' : 'pointer',
    fontSize: 12,
  });

  const tabStyle = (active: boolean) => ({
    padding: '6px 12px',
    background: active ? '#337ab7' : '#1e1e1e',
    color: active ? '#fff' : '#aaa',
    border: '1px solid #333',
    borderRadius: 4,
    cursor: 'pointer',
    fontSize: 13,
  });

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 4 }}>HITL (Human-in-the-Loop)</h1>
      <p style={{ color: '#999', fontSize: 13, marginBottom: 12 }}>
        Workflow-Gates entscheiden und offene Tool-Permissions beantworten.
      </p>

      <div style={{ display: 'flex', gap: 8, marginBottom: 16 }}>
        <button style={tabStyle(tab === 'workflow')} onClick={() => setTab('workflow')}>
          Workflow HITL ({tasks.length})
        </button>
        <button style={tabStyle(tab === 'permissions')} onClick={() => setTab('permissions')}>
          Tool-Permissions
        </button>
      </div>

      {tab === 'workflow' && (
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
          <div style={{ display: 'grid', gap: 6 }}>
            {tasksLoading ? (
              <p style={{ color: '#999' }}>Loading...</p>
            ) : tasks.length === 0 ? (
              <p style={{ color: '#999' }}>Keine offenen HITL-Tasks.</p>
            ) : (
              tasks.map((task) => (
                <div
                  key={task.taskId}
                  onClick={() => {
                    setSelectedTask(task);
                    setFeedback('');
                  }}
                  style={{
                    padding: 10,
                    background: '#1e1e1e',
                    borderRadius: 6,
                    border: '1px solid #333',
                    cursor: 'pointer',
                    outline: selectedTask?.taskId === task.taskId ? '2px solid #337ab7' : 'none',
                  }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                    <span style={{ fontSize: 13, fontWeight: 'bold', color: '#f0ad4e' }}>
                      {task.title || task.nodeId}
                    </span>
                    <span style={{ fontSize: 11, color: '#999' }}>{task.status}</span>
                  </div>
                  <div style={{ fontSize: 11, color: '#999', marginTop: 4 }}>
                    {task.workflowName || task.workflowId} · {task.assignee}
                  </div>
                  <div style={{ fontSize: 11, color: '#555', marginTop: 2, fontFamily: 'monospace' }}>
                    {task.runId}
                  </div>
                </div>
              ))
            )}
          </div>

          <div>
            {!selectedTask ? (
              <p style={{ color: '#999' }}>Task auswählen.</p>
            ) : (
              <div style={{ padding: 14, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333' }}>
                <h2 style={{ fontSize: 17, color: '#5bc0de', margin: '0 0 8px' }}>
                  {selectedTask.title || selectedTask.nodeId}
                </h2>
                <div style={{ fontSize: 12, color: '#aaa', lineHeight: 1.6 }}>
                  <div>Workflow: {selectedTask.workflowName || selectedTask.workflowId}</div>
                  <div>Node: {selectedTask.nodeId}</div>
                  <div>Assignee: {selectedTask.assignee}</div>
                  <div>Run: {selectedTask.runId}</div>
                  <div>Pausiert seit: {selectedTask.updatedAt}</div>
                </div>

                {selectedTask.input && (
                  <pre style={{ marginTop: 10, padding: 8, background: '#111', color: '#bbb', fontSize: 11, maxHeight: 160, overflow: 'auto', whiteSpace: 'pre-wrap' }}>
                    {selectedTask.input}
                  </pre>
                )}

                <label style={{ display: 'block', marginTop: 12, fontSize: 12, color: '#aaa' }}>
                  Feedback / Begründung
                  <textarea
                    value={feedback}
                    onChange={(e) => setFeedback(e.target.value)}
                    rows={4}
                    style={{ display: 'block', width: '100%', marginTop: 4, padding: 6, background: '#111', color: '#ddd', border: '1px solid #333', borderRadius: 4 }}
                  />
                </label>

                <div style={{ display: 'flex', gap: 6, marginTop: 12, flexWrap: 'wrap' }}>
                  <button disabled={busy} onClick={() => decideTask('approve')} style={btn('#27ae60', busy)}>
                    Approve
                  </button>
                  <button disabled={busy} onClick={() => decideTask('continue')} style={btn('#2980b9', busy)}>
                    Continue
                  </button>
                  <button disabled={busy} onClick={() => decideTask('rework')} style={btn('#f39c12', busy)}>
                    Rework
                  </button>
                  <button disabled={busy} onClick={() => decideTask('rejected')} style={btn('#c0392b', busy)}>
                    Reject
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      )}

      {tab === 'permissions' && (
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
          <div style={{ display: 'grid', gap: 6 }}>
            {runs.length === 0 ? (
              <p style={{ color: '#999' }}>Keine Runs verfügbar.</p>
            ) : (
              runs.map((r) => (
                <div
                  key={r.runId}
                  onClick={() => loadPending(r)}
                  style={{
                    padding: 10,
                    background: '#1e1e1e',
                    borderRadius: 6,
                    border: '1px solid #333',
                    cursor: 'pointer',
                    outline: selected?.runId === r.runId ? '2px solid #337ab7' : 'none',
                  }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                    <span style={{ fontFamily: 'monospace', fontSize: 12, color: '#5bc0de' }}>{r.runId}</span>
                    <span style={{ fontSize: 12, color: '#999' }}>{r.status}</span>
                  </div>
                  <div style={{ fontSize: 11, color: '#555', marginTop: 4 }}>{r.workflowId} · {r.startedAt}</div>
                </div>
              ))
            )}
          </div>
          <div>
            {!selected ? (
              <p style={{ color: '#999' }}>Run auswählen.</p>
            ) : loadingPending ? (
              <p style={{ color: '#999' }}>Loading permissions...</p>
            ) : pending.length === 0 ? (
              <p style={{ color: '#999' }}>Keine ausstehenden Permissions.</p>
            ) : (
              <div style={{ display: 'grid', gap: 6 }}>
                {pending.map((p) => (
                  <div key={p.id} style={{ padding: 12, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333' }}>
                    <div style={{ fontSize: 13, fontWeight: 'bold', color: '#f0ad4e' }}>{p.action}</div>
                    <div style={{ fontSize: 11, color: '#d4d4d4', marginTop: 4, whiteSpace: 'pre-wrap', wordBreak: 'break-all' }}>
                      {(p.resources || []).join('\n')}
                    </div>
                    {p.message && <div style={{ fontSize: 11, color: '#555', marginTop: 4 }}>{p.message}</div>}
                    <div style={{ display: 'flex', gap: 6, marginTop: 8 }}>
                      <button onClick={() => decidePermission(p, true)} style={btn('#27ae60')}>Genehmigen</button>
                      <button onClick={() => decidePermission(p, false)} style={btn('#c0392b')}>Ablehnen</button>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
