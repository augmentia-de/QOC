import { useEffect, useMemo, useState } from 'react';
import { QocApi } from '../services/qocApi.ts';
import { SchemaSource } from '../components/SchemaSource.tsx';
import { AgentConfigOverlay } from '../components/AgentConfigOverlay.tsx';
import { agentToForm, emptyAgentForm, formToAgent } from '../services/agentConfig.ts';
import { AGENT_PRESETS } from './agentPresets.ts';

const inp = { width: '100%', padding: '6px 8px', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, fontSize: 12 };

export default function Agents() {
  const [agents, setAgents] = useState<any[]>([]);
  const [loading, setLoading] = useState(true);
  const [editing, setEditing] = useState<any | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [collapsed, setCollapsed] = useState<Set<string>>(() => {
    try {
      const raw = localStorage.getItem('qoc-agent-groups-collapsed');
      return new Set(raw ? JSON.parse(raw) : []);
    } catch { return new Set(); }
  });

  const persistCollapsed = (next: Set<string>) => {
    setCollapsed(next);
    try { localStorage.setItem('qoc-agent-groups-collapsed', JSON.stringify([...next])); } catch { /* ignore */ }
  };

  const toggleGroup = (cat: string) => {
    const next = new Set(collapsed);
    if (next.has(cat)) next.delete(cat); else next.add(cat);
    persistCollapsed(next);
  };

  const grouped = useMemo(() => {
    const map = new Map<string, any[]>();
    for (const a of agents) {
      const cat = (a.category || '').trim() || 'Uncategorized';
      if (!map.has(cat)) map.set(cat, []);
      map.get(cat)!.push(a);
    }
    return [...map.entries()]
      .sort((a, b) => a[0].localeCompare(b[0]))
      .map(([cat, list]) => [cat, [...list].sort((x, y) => String(x.name || x.id || '').localeCompare(String(y.name || y.id || '')))]) as [string, any[]];
  }, [agents]);

  const load = async () => {
    setLoading(true);
    try {
      const res = await QocApi.agents.list();
      setAgents(Array.isArray(res.agents) ? res.agents : []);
    } catch (e) { console.error(e); }
    finally { setLoading(false); }
  };

  useEffect(() => { load(); }, []);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const name = params.get('agent');
    if (!name) return;
    const found = agents.find((a) => a.name === name || a.id === name);
    if (found) { setEditing(agentToForm(found)); setShowForm(true); }
  }, [agents]);

  const handleSave = async () => {
    if (!editing) return;
    const agent = formToAgent(editing);
    try {
      // Save-time permission check: warn if active tools are currently denied.
      const check: any = await (QocApi.agents as any).permissionCheck?.(agent).catch(() => null);
      if (check && Array.isArray(check.deniedTools) && check.deniedTools.length > 0) {
        const ok = window.confirm(
          `Diese Tools sind im aktuellen Permission-Modus (${check.permissionDefault}) gesperrt: ${check.deniedTools.join(', ')}.\\n` +
          `Trotzdem speichern? (Berechtigung kann über Permission-Regeln oder den Modus freigegeben werden.)`
        );
        if (!ok) return;
      }
      // The id is the identity. Deriving it from a mutable name creates a
      // second agent with default values instead of updating the loaded one.
      const id = editing.id || editing.name;
      const exists = Boolean(id && agents.some((a: any) => a.id === id));
      if (exists) {
        await QocApi.agents.save(id, agent);
      } else {
        await QocApi.agents.create(agent);
      }
      setShowForm(false); setEditing(null); load();
    } catch (e) { console.error(e); alert('Save failed'); }
  };

  const handleDelete = async (id: string) => {
    if (!window.confirm(`Delete agent "${id}"?`)) return;
    try { await QocApi.agents.delete(id); load(); }
    catch (e) { console.error(e); alert('Delete failed'); }
  };

  const handleNew = () => { setEditing(emptyAgentForm()); setShowForm(true); };
  const handleEdit = (a: any) => {
    const form = agentToForm(a);
    const match = AGENT_PRESETS.find((p) =>
      p.tools.length === form.tools.length && p.tools.every((t) => form.tools.includes(t)) &&
      p.permissions.length === form.permissionRules.length
    );
    setEditing({ ...form, permissionPreset: match ? match.id : '' });
    setShowForm(true);
  };

  if (loading) return <div style={{ padding: 24, color: '#999' }}>Loading agents...</div>;

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 16 }}>
        <h1 style={{ fontSize: 22, color: '#5bc0de' }}>Agents</h1>
        <button onClick={handleNew} style={{ padding: '6px 14px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 13 }}>+ New agent</button>
      </div>

      {showForm && editing && (
        <AgentConfigOverlay
          open={true}
          agent={editing}
          onChange={(patch) => setEditing((prev) => (prev ? { ...prev, ...patch } : prev))}
          onClose={() => { setShowForm(false); setEditing(null); }}
          onSave={handleSave}
          showWorkflowActions={false}
        />
      )}

      {agents.length === 0 ? (
        <p style={{ color: '#999' }}>No agents in store. Create one with "+ New agent".</p>
      ) : (
        <div style={{ display: 'grid', gap: 12 }}>
          <div style={{ display: 'flex', gap: 8 }}>
            <button onClick={() => persistCollapsed(new Set())} style={{ padding: '4px 10px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Alle aufklappen</button>
            <button onClick={() => persistCollapsed(new Set(grouped.map(([c]) => c)))} style={{ padding: '4px 10px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Alle zuklappen</button>
          </div>
          {grouped.map(([cat, list]) => {
            const isCollapsed = collapsed.has(cat);
            return (
              <div key={cat} style={{ background: '#1a1a1a', borderRadius: 6, border: '1px solid #333', overflow: 'hidden' }}>
                <button
                  onClick={() => toggleGroup(cat)}
                  style={{ width: '100%', display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '8px 12px', background: '#2d2d2d', border: 'none', color: '#d4d4d4', cursor: 'pointer', fontSize: 13, fontWeight: 'bold' }}
                >
                  <span>{isCollapsed ? '▸' : '▾'} {cat}</span>
                  <span style={{ fontSize: 11, color: '#999' }}>{list.length}</span>
                </button>
                {!isCollapsed && (
                  <div style={{ display: 'grid', gap: 8, padding: 8 }}>
                    {list.map((a: any) => (
                      <div key={a.id} style={{ padding: 12, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                        <div>
                          <span style={{ fontWeight: 'bold' }}>{a.name || a.id}</span>
                          <span style={{ fontSize: 11, color: '#999', fontFamily: 'monospace', marginLeft: 8 }}>{a.model}</span>
                          <div style={{ fontSize: 11, color: '#999', marginTop: 4 }}>Temp: {a.temperature} · MaxTokens: {a.maxTokens} · Tools: {(a.tools || []).join(', ') || 'none'}</div>
                        </div>
                        <div style={{ display: 'flex', gap: 6 }}>
                          <button onClick={() => handleEdit(a)} style={{ padding: '4px 10px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Edit</button>
                          <button onClick={() => handleDelete(a.id)} style={{ padding: '4px 10px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 11 }}>Delete</button>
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
    </div>
  );
}
