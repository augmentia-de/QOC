import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { QocApi } from '../services/qocApi.ts';

interface WorkflowItem {
  id: string;
  name: string;
}

export default function Workflows() {
  const [workflows, setWorkflows] = useState<WorkflowItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [newName, setNewName] = useState('');
  const [runTarget, setRunTarget] = useState<string | null>(null);
  const [runInput, setRunInput] = useState('Hello');
  const [runBusy, setRunBusy] = useState(false);
  const [runResult, setRunResult] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    try {
      const res = await QocApi.workflows.list();
      const ids: string[] = Array.isArray(res.workflows) ? res.workflows : [];
      const items = await Promise.all(ids.map(async (id) => {
        try {
          const def = await QocApi.workflows.get(id);
          return { id, name: def?.name || id };
        } catch {
          return { id, name: id };
        }
      }));
      setWorkflows(items);
    } catch (e) {
      console.error(e);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => { load(); }, []);

  const create = async () => {
    if (!newName.trim()) return;
    try {
      await QocApi.workflows.create({ name: newName.trim() });
      setNewName('');
      load();
    } catch (e) {
      console.error(e);
      alert('Erstellen fehlgeschlagen');
    }
  };

  const handleDelete = async (id: string) => {
    const name = workflows.find((w) => w.id === id)?.name || id;
    if (!window.confirm(`Workflow "${name}" wirklich löschen?`)) return;
    try {
      await QocApi.workflows.delete(id);
      load();
    } catch (e) {
      console.error(e);
      alert('Löschen fehlgeschlagen');
    }
  };

  const openRun = (id: string) => {
    setRunTarget(id);
    setRunInput('Hello');
    setRunResult(null);
  };

  const closeRun = () => {
    if (runBusy) return;
    setRunTarget(null);
    setRunResult(null);
  };

  const handleRun = async () => {
    if (!runTarget) return;
    setRunBusy(true);
    setRunResult(null);
    try {
      const res = await QocApi.workflows.runById(runTarget, { input: runInput });
      setRunResult('Ergebnis: ' + (res.result || 'OK') + (res.runId ? '\nRun: ' + res.runId : ''));
    } catch (e) {
      console.error(e);
      setRunResult('Fehler: ' + (e instanceof Error ? e.message : String(e)));
    } finally {
      setRunBusy(false);
    }
  };

  const inputStyle = { padding: '6px 10px', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, fontSize: 13 };

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 16 }}>Workflows</h1>
      <div style={{ display: 'flex', gap: 8, marginBottom: 16 }}>
        <input value={newName} onChange={(e) => setNewName(e.target.value)} placeholder="Name des neuen Workflows" style={{ ...inputStyle, flex: 1, maxWidth: 300 }} />
        <button onClick={create} style={{ padding: '6px 14px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 13 }}>+ Neuer Workflow</button>
      </div>
      {loading ? (
        <p style={{ color: '#999' }}>Lade...</p>
      ) : workflows.length === 0 ? (
        <p style={{ color: '#999' }}>Keine Workflows vorhanden.</p>
      ) : (
        <div style={{ display: 'grid', gap: 8 }}>
          {workflows.map((wf) => (
            <div key={wf.id} style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: 12, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333' }}>
              <Link to={`/workflows/${wf.id}`} title={wf.id} style={{ color: '#5bc0de', textDecoration: 'none' }}>{wf.name}</Link>
              <div style={{ display: 'flex', gap: 8 }}>
                <button onClick={() => openRun(wf.id)} style={{ padding: '4px 10px', background: '#d9534f', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Run</button>
                <button onClick={() => handleDelete(wf.id)} style={{ padding: '4px 10px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Löschen</button>
              </div>
            </div>
          ))}
        </div>
      )}

      {runTarget && (
        <div style={{ position: 'fixed', top: 0, left: 0, right: 0, bottom: 0, background: 'rgba(0,0,0,0.7)', display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 1000 }}>
          <div style={{ background: '#2d2d2d', padding: 16, borderRadius: 8, width: 520, maxHeight: '80vh', overflow: 'auto', color: '#d4d4d4', fontSize: 12 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
              <h3 style={{ margin: 0 }}>Run workflow – {workflows.find((w) => w.id === runTarget)?.name || runTarget}</h3>
              <button onClick={closeRun} disabled={runBusy} style={{ background: 'none', border: 'none', color: '#999', cursor: runBusy ? 'not-allowed' : 'pointer', fontSize: 16 }}>x</button>
            </div>
            <p style={{ fontSize: 11, color: '#999', margin: '0 0 8px' }}>Provide the initial data for this run. Prefilled with an example; use JSON when a structure is defined.</p>
            <textarea value={runInput} onChange={(e) => setRunInput(e.target.value)} style={{ width: '100%', height: 140, background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555', fontFamily: 'monospace', fontSize: 11, resize: 'vertical' }} />
            {runResult && <pre style={{ marginTop: 8, fontSize: 11, color: '#5cb85c', background: '#161616', padding: 8, borderRadius: 4, whiteSpace: 'pre-wrap' }}>{runResult}</pre>}
            <div style={{ marginTop: 8, display: 'flex', gap: 8 }}>
              <button onClick={handleRun} disabled={runBusy} style={{ background: '#d9534f', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, cursor: runBusy ? 'not-allowed' : 'pointer', opacity: runBusy ? 0.6 : 1 }}>{runBusy ? 'Läuft…' : 'Run'}</button>
              <button onClick={closeRun} disabled={runBusy} style={{ background: '#555', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, cursor: runBusy ? 'not-allowed' : 'pointer', opacity: runBusy ? 0.6 : 1 }}>Schließen</button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
