import { useEffect, useMemo, useState } from 'react';
import { QocApi } from '../services/qocApi.ts';
import { SchemaSource } from '../components/SchemaSource.tsx';
import { AgentConfigOverlay, AgentForm } from '../components/AgentConfigOverlay.tsx';
import { AGENT_PRESETS } from './agentPresets.ts';

const emptyAgent: AgentForm = {
  name: '', version: '1.0.0', category: '', model: '',
  temperature: 0.3, maxTokens: 4096, topP: 1.0, tools: [], permissionRules: [], permissionPreset: '', guardrailsInput: '', guardrailsOutput: '', dataPolicyRules: '',
  hooks: '', jsonOutput: false, active: true, ownerId: '',
  mode: 'all', skills: '', permissions: '', prompt: '', schema: '', requiresHITL: false,
  maxTurns: 10, maxCost: 1.0,
};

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
    if (found) { setEditing({ ...found }); setShowForm(true); }
  }, [agents]);

  const toAgent = (f: AgentForm) => ({
    id: f.name,
    name: f.name,
    version: f.version,
    category: f.category,
    model: '',
    temperature: f.temperature,
    maxTokens: f.maxTokens,
    topP: f.topP,
    maxTurns: f.maxTurns,
    maxCost: f.maxCost,
    requiresHITL: f.requiresHITL,
    tools: f.tools,
    permissions: f.permissionRules,
    guardrailsInput: f.guardrailsInput.split(',').map((s) => s.trim()).filter(Boolean),
    guardrailsOutput: f.guardrailsOutput.split(',').map((s) => s.trim()).filter(Boolean),
    hooks: f.hooks.split(',').map((s) => s.trim()).filter(Boolean),
    dataPolicyRules: f.dataPolicyRules || '',
    jsonOutput: f.jsonOutput,
    active: f.active,
    systemPrompt: f.prompt.trim() ? f.prompt : 'You are an agent. Use your available tools to fulfill the task.',
    responseSchema: f.schema.trim() ? (() => { try { return JSON.parse(f.schema); } catch { return null; } })() : null,
    ownerId: f.ownerId,
    rolesAllowed: (f.permissions || '').split(',').map((s) => s.trim()).filter(Boolean).length
      ? (f.permissions || '').split(',').map((s) => s.trim()).filter(Boolean)
      : ['*'],
    mode: f.mode,
    skills: f.skills.split(',').map((s) => s.trim()).filter(Boolean),
  });

  const handleSave = async () => {
    if (!editing) return;
    const agent = toAgent(editing);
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
      if (editing.name && agents.find((a: any) => a.id === editing.name || a.name === editing.name)) {
        await QocApi.agents.save(editing.name, agent);
      } else {
        const created = await QocApi.agents.create(agent);
        setEditing(created ? { ...editing, name: (created as any).name || editing.name } : editing);
      }
      setShowForm(false); setEditing(null); load();
    } catch (e) { console.error(e); alert('Save failed'); }
  };

  const handleDelete = async (id: string) => {
    if (!window.confirm(`Delete agent "${id}"?`)) return;
    try { await QocApi.agents.delete(id); load(); }
    catch (e) { console.error(e); alert('Delete failed'); }
  };

  const handleNew = () => { setEditing({ ...emptyAgent }); setShowForm(true); };
  const handleEdit = (a: any) => {
    setEditing({
      name: a.name || a.id || '',
      version: a.version || '1.0.0',
      category: a.category || '',
      model: '',
      temperature: a.temperature ?? 0.3,
      maxTokens: a.maxTokens ?? 4096,
      topP: a.topP ?? 1.0,
      permissions: Array.isArray(a.rolesAllowed) ? a.rolesAllowed.join(', ') : (a.permissions || ''),
      prompt: a.systemPrompt || '',
      jsonOutput: !!a.jsonOutput,
      schema: a.responseSchema ? JSON.stringify(a.responseSchema, null, 2) : '',
      tools: Array.isArray(a.tools) ? a.tools : [],
      permissionRules: Array.isArray(a.permissions) ? a.permissions : [],
      permissionPreset: (() => {
        const tools = Array.isArray(a.tools) ? a.tools : [];
        const perms = Array.isArray(a.permissions) ? a.permissions : [];
        const match = AGENT_PRESETS.find((p) =>
          p.tools.length === tools.length && p.tools.every((t) => tools.includes(t)) &&
          p.permissions.length === perms.length
        );
        return match ? match.id : '';
      })(),
      guardrailsInput: Array.isArray(a.guardrailsInput) ? a.guardrailsInput.join(', ') : '',
      guardrailsOutput: Array.isArray(a.guardrailsOutput) ? a.guardrailsOutput.join(', ') : '',
      hooks: Array.isArray(a.hooks) ? a.hooks.join(', ') : '',
      dataPolicyRules: typeof a.dataPolicyRules === 'string' ? a.dataPolicyRules : '',
      mode: a.mode || 'all',
      skills: Array.isArray(a.skills) ? a.skills.join(', ') : '',
      ownerId: a.ownerId || '',
      maxTurns: typeof a.maxTurns === 'number' ? a.maxTurns : 10,
      maxCost: typeof a.maxCost === 'number' ? a.maxCost : 1.0,
      active: a.active !== false,
      requiresHITL: Boolean(a.requiresHITL),
    });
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
