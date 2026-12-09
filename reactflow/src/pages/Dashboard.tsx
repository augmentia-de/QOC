import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { QocApi, Runs } from '../services/qocApi.ts';
import { apiFetch } from '@shared/auth';

type LoadState = 'loading' | 'ok' | 'error';

interface Tile {
  label: string;
  value: string;
  state: LoadState;
  color: string;
  title?: string;
  link?: string;
}

/** Every tile shows measured data, a transient "…" while loading, or an error. No placeholders. */
export default function Dashboard() {
  const [health, setHealth] = useState<'up' | 'down' | 'unknown'>('unknown');
  const [wfCount, setWfCount] = useState<LoadState>('loading');
  const [wfValue, setWfValue] = useState('');
  const [runState, setRunState] = useState<LoadState>('loading');
  const [runValue, setRunValue] = useState('');
  const [runTitle, setRunTitle] = useState('');
  const [hitlState, setHitlState] = useState<LoadState>('loading');
  const [hitlValue, setHitlValue] = useState('');
  const [hitlTitle, setHitlTitle] = useState('');
  const workflowsEnabled = typeof window === 'undefined' || (window as any).QOC_AUTH?.workflowsEnabled !== false;

  const load = useCallback(async () => {
    QocApi.health.check().then(() => setHealth('up')).catch(() => setHealth('down'));

    if (workflowsEnabled) {
      setWfCount('loading');
      QocApi.workflows.list()
        .then((r: any) => {
          setWfValue(String(Array.isArray(r.workflows) ? r.workflows.length : 0));
          setWfCount('ok');
        })
        .catch(() => setWfCount('error'));

      setRunState('loading');
      Runs.list(50)
        .then((r: any) => {
          const runs: any[] = Array.isArray(r.runs) ? r.runs : [];
          const active = runs.filter((run) => run.status === 'RUNNING' || run.status === 'PAUSED').length;
          setRunValue(active > 0 ? `${active} aktiv` : 'keine aktiv');
          setRunTitle(`${runs.length} Run(s) geladen (max. 50)`);
          setRunState('ok');
        })
        .catch(() => setRunState('error'));
    }

    setHitlState('loading');
    try {
      const summary = await apiFetch('/api/hitl/summary', { headers: { 'X-QOC-User': (localStorage.getItem('qoc-user') || 'dev') } });
      if (!summary.ok) throw new Error('HTTP ' + summary.status);
      const data = await summary.json();
      const questions = typeof data.questions === 'number' ? data.questions : 0;
      const permissions = typeof data.permissions === 'number' ? data.permissions : 0;
      const total = questions + permissions;
      setHitlValue(total > 0 ? String(total) : '0');
      setHitlTitle(`${questions} Frage(n), ${permissions} Permission(s)`);
      setHitlState('ok');
    } catch {
      setHitlState('error');
    }
  }, [workflowsEnabled]);

  useEffect(() => { load(); }, [load]);

  const errorText = 'nicht verfügbar';

  const tileCandidates: (Tile | null)[] = [
    {
      label: 'Backend',
      value: health === 'up' ? 'erreichbar' : health === 'down' ? 'nicht erreichbar' : '…',
      state: (health === 'unknown' ? 'loading' : 'ok') as LoadState,
      color: health === 'up' ? '#5cb85c' : health === 'down' ? '#d9534f' : '#999',
    },
    workflowsEnabled ? {
      label: 'Workflows',
      value: wfCount === 'ok' ? wfValue : wfCount === 'error' ? errorText : '…',
      state: wfCount,
      color: '#5bc0de',
      link: '/workflows',
    } : null,
    workflowsEnabled ? {
      label: 'Runs',
      value: runState === 'ok' ? runValue : runState === 'error' ? errorText : '…',
      state: runState,
      color: runState === 'error' ? '#d9534f' : '#5cb85c',
      title: runTitle,
      link: '/runs',
    } : null,
    {
      label: 'Offene HITL-Aufgaben',
      value: hitlState === 'ok' ? hitlValue : hitlState === 'error' ? errorText : '…',
      state: hitlState,
      color: hitlState === 'error' ? '#d9534f' : '#f0ad4e',
      title: hitlTitle,
      link: '/hitl',
    },
  ];
  const tiles = tileCandidates.filter((tile): tile is Tile => tile !== null);

  const box = (tile: Tile) => (
    <div
      key={tile.label}
      style={{ background: '#1e1e1e', borderRadius: 8, padding: 16, border: '1px solid #333', minWidth: 160 }}
      title={tile.title || undefined}
    >
      <div style={{ color: '#999', fontSize: 12 }}>{tile.label}</div>
      <div style={{ fontSize: 22, fontWeight: 'bold', color: tile.color }}>{tile.value}</div>
      {tile.link ? (
        <Link to={tile.link} style={{ color: '#4f8cff', fontSize: 12, textDecoration: 'none' }}>öffnen →</Link>
      ) : null}
    </div>
  );

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
        <h1 style={{ fontSize: 22, color: '#5bc0de', margin: 0 }}>Dashboard</h1>
        <button onClick={() => void load()} style={{ padding: '6px 14px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 13 }}>
          Aktualisieren
        </button>
      </div>
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: 12, marginBottom: 24 }}>
        {tiles.map(box)}
      </div>
      <div style={{ display: 'flex', gap: 12, flexWrap: 'wrap' }}>
        <Link to="/chat" style={{ padding: '8px 16px', background: '#337ab7', color: '#fff', borderRadius: 4, textDecoration: 'none', fontSize: 13 }}>Zum Chat →</Link>
        {workflowsEnabled && (
          <Link to="/workflows" style={{ padding: '8px 16px', background: '#2d2d2d', color: '#d4d4d4', borderRadius: 4, textDecoration: 'none', fontSize: 13, border: '1px solid #555' }}>Workflows verwalten →</Link>
        )}
      </div>
    </div>
  );
}
