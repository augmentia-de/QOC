import { apiFetch } from '../../shared/auth'
import { useEffect, useState } from 'react';
import { HITL_TASKS_CHANGED_EVENT } from '../hooks/useHitlTaskCount.ts';
import { useIsMobile } from '../hooks/useMediaQuery.ts';
import { useUiMode } from '../uiMode';

interface QuestionOption {
  label: string;
  description?: string;
}

interface QuestionEntry {
  header?: string;
  question: string;
  multiple?: boolean;
  options?: QuestionOption[];
}

interface QuestionInfo {
  id: string;
  sessionId?: string;
  sessionTitle?: string;
  questions?: QuestionEntry[];
}

interface Permission {
  id: string;
  sessionId: string;
  action: string;
  resources?: string[];
  save?: string[];
  message?: string;
}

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

type Tab = 'questions' | 'permissions' | 'workflow';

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
  const workflowsEnabled = typeof window === 'undefined' || (window as any).QOC_AUTH?.workflowsEnabled !== false;
  const isMobile = useIsMobile();
  const { isExpert } = useUiMode();
  const [tab, setTab] = useState<Tab>('questions');
  const [actionError, setActionError] = useState('');

  const [questions, setQuestions] = useState<QuestionInfo[]>([]);
  const [questionsLoading, setQuestionsLoading] = useState(true);
  const [questionText, setQuestionText] = useState<Record<string, string>>({});
  const [questionSelected, setQuestionSelected] = useState<Record<string, string[]>>({});
  const [questionBusy, setQuestionBusy] = useState<string | null>(null);

  const [permissions, setPermissions] = useState<Permission[]>([]);
  const [permissionsLoading, setPermissionsLoading] = useState(true);
  const [permissionFeedback, setPermissionFeedback] = useState<Record<string, string>>({});
  const [permissionBusy, setPermissionBusy] = useState<string | null>(null);

  const [tasks, setTasks] = useState<HitlTask[]>([]);
  const [tasksLoading, setTasksLoading] = useState(workflowsEnabled);
  const [selectedTask, setSelectedTask] = useState<HitlTask | null>(null);
  const [feedback, setFeedback] = useState('');
  const [busy, setBusy] = useState(false);

  const loadQuestions = async () => {
    setQuestionsLoading(true);
    try {
      const res = await apiFetch('/api/questions', { headers: userHeaders() });
      const data = await readJson(res);
      if (!res.ok) throw new Error(data.error || 'Fragen konnten nicht geladen werden');
      setQuestions(Array.isArray(data.data) ? data.data : []);
    } catch (e) {
      console.error(e);
      setQuestions([]);
    } finally {
      setQuestionsLoading(false);
    }
  };

  const loadPermissions = async () => {
    setPermissionsLoading(true);
    try {
      const res = await apiFetch('/api/hitl/permissions', { headers: userHeaders() });
      const data = await readJson(res);
      if (!res.ok) throw new Error(data.error || 'Permissions konnten nicht geladen werden');
      setPermissions(Array.isArray(data.data) ? data.data : []);
    } catch (e) {
      console.error(e);
      setPermissions([]);
    } finally {
      setPermissionsLoading(false);
    }
  };

  const loadTasks = async () => {
    if (!workflowsEnabled) return;
    setTasksLoading(true);
    try {
      const res = await apiFetch('/api/hitl/tasks?limit=100', { headers: userHeaders() });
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

  useEffect(() => {
    void loadQuestions();
    void loadPermissions();
    void loadTasks();
    // The page must stay current while it is open: the nav badge polls, so
    // the inbox must too. Refresh on visibility and after every decision.
    const refreshAll = () => {
      void loadQuestions();
      void loadPermissions();
      void loadTasks();
    };
    const onChanged = () => { if (document.visibilityState === 'visible') refreshAll(); };
    const timer = window.setInterval(onChanged, 5000);
    window.addEventListener(HITL_TASKS_CHANGED_EVENT, onChanged);
    document.addEventListener('visibilitychange', onChanged);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener(HITL_TASKS_CHANGED_EVENT, onChanged);
      document.removeEventListener('visibilitychange', onChanged);
    };
  }, []);

  const replyQuestion = async (q: QuestionInfo) => {
    if (!q.id || !q.sessionId) return;
    setQuestionBusy(q.id);
    try {
      const selected = (q.questions || []).flatMap((_, index) => questionSelected[`${q.id}:${index}`] || []);
      const text = questionText[q.id] || '';
      const res = await apiFetch(`/api/session/${encodeURIComponent(q.sessionId)}/question/${encodeURIComponent(q.id)}/reply`, {
        method: 'POST',
        headers: jsonHeaders(),
        body: JSON.stringify({ selected, text }),
      });
      const data = await readJson(res);
      if (!res.ok) throw new Error(data.message || 'Antwort fehlgeschlagen');
      setQuestionText((prev) => ({ ...prev, [q.id]: '' }));
      setQuestionSelected((prev) => {
        const next = { ...prev };
        for (const key of Object.keys(next)) {
          if (key.startsWith(`${q.id}:`)) delete next[key];
        }
        return next;
      });
      await Promise.all([loadQuestions(), loadPermissions()]);
      setActionError('');
      window.dispatchEvent(new Event(HITL_TASKS_CHANGED_EVENT));
    } catch (e) {
      console.error(e);
      setActionError(e instanceof Error ? e.message : 'Antwort fehlgeschlagen');
    } finally {
      setQuestionBusy(null);
    }
  };

  const decidePermission = async (p: Permission, reply: 'ONCE' | 'ALWAYS' | 'REJECT') => {
    setPermissionBusy(p.id);
    try {
      const res = await apiFetch(`/api/session/${encodeURIComponent(p.sessionId)}/permission/${encodeURIComponent(p.id)}/reply`, {
        method: 'POST',
        headers: jsonHeaders(),
        body: JSON.stringify({ reply, feedback: permissionFeedback[p.id] || '' }),
      });
      if (!res.ok) {
        const data = await readJson(res);
        throw new Error(data.message || 'Entscheidung fehlgeschlagen');
      }
      setPermissionFeedback((prev) => ({ ...prev, [p.id]: '' }));
      await Promise.all([loadPermissions(), loadQuestions()]);
      setActionError('');
      window.dispatchEvent(new Event(HITL_TASKS_CHANGED_EVENT));
    } catch (e) {
      console.error(e);
      setActionError(e instanceof Error ? e.message : 'Entscheidung fehlgeschlagen');
    } finally {
      setPermissionBusy(null);
    }
  };

  const decideTask = async (decision: string) => {
    if (!selectedTask) return;
    setBusy(true);
    try {
      const res = await apiFetch(`/api/hitl/tasks/${encodeURIComponent(selectedTask.runId)}/decision`, {
        method: 'POST',
        headers: jsonHeaders(),
        body: JSON.stringify({ decision, feedback }),
      });
      const data = await readJson(res);
      if (!res.ok) throw new Error(data.error || 'Entscheidung fehlgeschlagen');
      setSelectedTask(null);
      setFeedback('');
      await loadTasks();
      setActionError('');
      window.dispatchEvent(new Event(HITL_TASKS_CHANGED_EVENT));
    } catch (e) {
      console.error(e);
      setActionError(e instanceof Error ? e.message : 'Entscheidung fehlgeschlagen');
    } finally {
      setBusy(false);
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

  const card = { padding: 12, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333' } as const;

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 4 }}>HITL (Human-in-the-Loop)</h1>
      <p style={{ color: '#999', fontSize: 13, marginBottom: 12 }}>
        Fragen beantworten, Tool-Permissions entscheiden{workflowsEnabled ? ' und Workflow-Gates freigeben' : ''}.
      </p>

      {actionError ? (
        <div style={{ padding: 10, marginBottom: 12, background: '#3a1f1f', border: '1px solid #8b3a3a', borderRadius: 4, color: '#ffb4b4' }}>
          Aktion fehlgeschlagen: {actionError}
        </div>
      ) : null}

      <div style={{ display: 'flex', gap: 8, marginBottom: 16, flexWrap: 'wrap' }}>
        <button style={tabStyle(tab === 'questions')} onClick={() => setTab('questions')}>
          Fragen ({questions.length})
        </button>
        <button style={tabStyle(tab === 'permissions')} onClick={() => setTab('permissions')}>
          Tool-Permissions ({permissions.length})
        </button>
        {workflowsEnabled && (
          <button style={tabStyle(tab === 'workflow')} onClick={() => setTab('workflow')}>
            Workflow HITL ({tasks.length})
          </button>
        )}
      </div>

      {tab === 'questions' && (
        <div style={{ display: 'grid', gap: 8 }}>
          {questionsLoading ? (
            <p style={{ color: '#999' }}>Loading...</p>
          ) : questions.length === 0 ? (
            <p style={{ color: '#999' }}>Keine offenen Fragen.</p>
          ) : questions.map((q) => (
            <div key={q.id} style={card}>
              <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                <span style={{ fontSize: 12, color: '#5bc0de', fontFamily: 'monospace' }}>{q.id}</span>
                <span style={{ fontSize: 11, color: '#777' }}>{q.sessionTitle || q.sessionId}</span>
              </div>
              {(q.questions || []).map((entry, index) => (
                <div key={`${q.id}-${index}`} style={{ marginTop: 10 }}>
                  {entry.header && <div style={{ fontSize: 12, color: '#f0ad4e', fontWeight: 'bold' }}>{entry.header}</div>}
                  <div style={{ fontSize: 13, marginTop: 2, whiteSpace: 'pre-wrap' }}>{entry.question}</div>
                  {Array.isArray(entry.options) && entry.options.length > 0 && (
                    <div style={{ display: 'grid', gap: 4, marginTop: 8 }}>
                      {entry.options.map((option) => {
                        const key = `${q.id}:${index}`;
                        const selected = questionSelected[key] || [];
                        const checked = selected.includes(option.label);
                        return (
                          <label key={option.label} style={{ fontSize: 12, color: '#ccc' }}>
                            <input
                              type={entry.multiple ? 'checkbox' : 'radio'}
                              name={`question-${q.id}-${index}`}
                              checked={checked}
                              onChange={() => setQuestionSelected((prev) => {
                                const current = prev[key] || [];
                                const next = entry.multiple
                                  ? (checked ? current.filter((value) => value !== option.label) : [...current, option.label])
                                  : [option.label];
                                return { ...prev, [key]: next };
                              })}
                              style={{ marginRight: 6 }}
                            />
                            {option.label}
                            {option.description ? <span style={{ color: '#888' }}> — {option.description}</span> : null}
                          </label>
                        );
                      })}
                    </div>
                  )}
                </div>
              ))}
              <textarea
                value={questionText[q.id] || ''}
                onChange={(e) => setQuestionText((prev) => ({ ...prev, [q.id]: e.target.value }))}
                placeholder="Antwort / Ergänzung (optional)…"
                rows={3}
                style={{ display: 'block', width: '100%', marginTop: 8, padding: 6, background: '#111', color: '#ddd', border: '1px solid #333', borderRadius: 4 }}
              />
              <button
                disabled={questionBusy === q.id}
                onClick={() => replyQuestion(q)}
                style={{ ...btn('#27ae60', questionBusy === q.id), marginTop: 8 }}
              >
                Antwort senden
              </button>
            </div>
          ))}
        </div>
      )}

      {tab === 'permissions' && (
        <div style={{ display: 'grid', gap: 8 }}>
          {permissionsLoading ? (
            <p style={{ color: '#999' }}>Loading...</p>
          ) : permissions.length === 0 ? (
            <p style={{ color: '#999' }}>Keine ausstehenden Permissions.</p>
          ) : permissions.map((p) => (
            <div key={`${p.sessionId}-${p.id}`} style={card}>
              <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                <span style={{ fontSize: 13, fontWeight: 'bold', color: '#f0ad4e' }}>{p.action}</span>
                <span style={{ fontSize: 11, color: '#777', fontFamily: 'monospace' }}>{p.sessionId}</span>
              </div>
              <div style={{ fontSize: 11, color: '#d4d4d4', marginTop: 6, whiteSpace: 'pre-wrap', wordBreak: 'break-all' }}>
                {(p.resources || []).join('\n')}
              </div>
              {p.message && <div style={{ fontSize: 11, color: '#777', marginTop: 4 }}>{p.message}</div>}
              <textarea
                value={permissionFeedback[p.id] || ''}
                onChange={(e) => setPermissionFeedback((prev) => ({ ...prev, [p.id]: e.target.value }))}
                placeholder="Feedback / Begründung (optional)…"
                rows={2}
                style={{ display: 'block', width: '100%', marginTop: 8, padding: 6, background: '#111', color: '#ddd', border: '1px solid #333', borderRadius: 4 }}
              />
              <div style={{ display: 'flex', gap: 6, marginTop: 8, flexWrap: 'wrap' }}>
                <button disabled={permissionBusy === p.id} onClick={() => decidePermission(p, 'ONCE')} style={btn('#27ae60', permissionBusy === p.id)}>Genehmigen</button>
                <button disabled={permissionBusy === p.id} onClick={() => decidePermission(p, 'ALWAYS')} style={btn('#2980b9', permissionBusy === p.id)}>Immer erlauben</button>
                <button disabled={permissionBusy === p.id} onClick={() => decidePermission(p, 'REJECT')} style={btn('#c0392b', permissionBusy === p.id)}>Ablehnen</button>
              </div>
            </div>
          ))}
        </div>
      )}

      {tab === 'workflow' && workflowsEnabled && (
        <div style={{ display: 'grid', gridTemplateColumns: isMobile ? '1fr' : '1fr 1fr', gap: 12 }}>
          <div style={{ display: 'grid', gap: 6 }}>
            {tasksLoading ? (
              <p style={{ color: '#999' }}>Loading...</p>
            ) : tasks.length === 0 ? (
              <p style={{ color: '#999' }}>Keine offenen Workflow-HITL-Tasks.</p>
            ) : tasks.map((task) => (
              <div
                key={task.taskId}
                onClick={() => { setSelectedTask(task); setFeedback(''); }}
                style={{
                  ...card,
                  cursor: 'pointer',
                  outline: selectedTask?.taskId === task.taskId ? '2px solid #337ab7' : 'none',
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                  <span style={{ fontSize: 13, fontWeight: 'bold', color: '#f0ad4e' }}>{task.title || task.nodeId}</span>
                  <span style={{ fontSize: 11, color: '#999' }}>{task.status}</span>
                </div>
                <div style={{ fontSize: 11, color: '#999', marginTop: 4 }}>
                  {task.workflowName || task.workflowId} · {task.assignee}
                </div>
                <div style={{ fontSize: 11, color: '#555', marginTop: 2, fontFamily: 'monospace' }}>{task.runId}</div>
              </div>
            ))}
          </div>
          <div>
            {!selectedTask ? (
              <p style={{ color: '#999' }}>Task auswählen.</p>
            ) : (
              <div style={card}>
                <h2 style={{ fontSize: 17, color: '#5bc0de', margin: '0 0 8px' }}>{selectedTask.title || selectedTask.nodeId}</h2>
                <div style={{ fontSize: 12, color: '#aaa', lineHeight: 1.6 }}>
                  <div>Workflow: {selectedTask.workflowName || selectedTask.workflowId}</div>
                  <div>Node: {selectedTask.nodeId}</div>
                  <div>Assignee: {selectedTask.assignee}</div>
                  <div>Run: {selectedTask.runId}</div>
                  <div>Pausiert seit: {selectedTask.updatedAt}</div>
                </div>
                {isExpert && selectedTask.input && (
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
                  <button disabled={busy} onClick={() => decideTask('approve')} style={btn('#27ae60', busy)}>Approve</button>
                  <button disabled={busy} onClick={() => decideTask('continue')} style={btn('#2980b9', busy)}>Continue</button>
                  <button disabled={busy} onClick={() => decideTask('rework')} style={btn('#f39c12', busy)}>Rework</button>
                  <button disabled={busy} onClick={() => decideTask('rejected')} style={btn('#c0392b', busy)}>Reject</button>
                </div>
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
