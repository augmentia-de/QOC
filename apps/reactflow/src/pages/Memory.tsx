import { useEffect, useState } from 'react';
import { QocApi } from '../services/qocApi.ts';

interface MemoryFact {
  factId: string;
  entity: string;
  relation: string;
  value: unknown;
  validFrom?: string;
  validTo?: string;
  confidence?: number;
  tier?: number;
  provenance?: string[];
  tags?: string[];
  scope?: { tenant?: string; project?: string; owner?: string };
}

const inputStyle = {
  width: '100%',
  padding: '6px 10px',
  background: '#1e1e1e',
  color: '#d4d4d4',
  border: '1px solid #555',
  borderRadius: 4,
  fontSize: 13,
};

export default function Memory() {
  const [facts, setFacts] = useState<MemoryFact[]>([]);
  const [retirements, setRetirements] = useState<any[]>([]);
  const [entity, setEntity] = useState('');
  const [text, setText] = useState('');
  const [includeRetired, setIncludeRetired] = useState(false);
  const [newEntity, setNewEntity] = useState('');
  const [newRelation, setNewRelation] = useState('');
  const [newValue, setNewValue] = useState('');
  const [provenance, setProvenance] = useState('');
  const [tags, setTags] = useState('');
  const [markdown, setMarkdown] = useState('- Quarkus: version = 3.40');
  const [extractTier, setExtractTier] = useState(0);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const load = async () => {
    setError('');
    try {
      const result = await QocApi.memory.list({ entity, text, includeRetired, limit: 200 });
      setFacts(Array.isArray(result?.data) ? result.data : []);
      const history = await QocApi.memory.retirements(50);
      setRetirements(Array.isArray(history?.data) ? history.data : []);
    } catch (e) {
      setFacts([]);
      setRetirements([]);
      setError(e instanceof Error ? e.message : String(e));
    }
  };

  useEffect(() => { load(); }, []);

  const create = async () => {
    if (!newEntity.trim() || !newRelation.trim() || !newValue.trim()) return;
    setBusy(true);
    try {
      await QocApi.memory.create({
        entity: newEntity,
        relation: newRelation,
        value: newValue,
        provenance: provenance.trim() ? [provenance.trim()] : [],
        tags: tags.trim() ? tags.split(',').map((tag) => tag.trim()).filter(Boolean) : [],
      });
      setNewEntity('');
      setNewRelation('');
      setNewValue('');
      setProvenance('');
      setTags('');
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const retire = async (id: string) => {
    const reason = window.prompt('Reason for retirement', 'superseded');
    if (reason === null) return;
    setBusy(true);
    try {
      await QocApi.memory.retire(id, { reason });
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const remove = async (id: string) => {
    if (!window.confirm('Hard-delete this fact?')) return;
    setBusy(true);
    try {
      await QocApi.memory.delete(id);
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const importMarkdown = async () => {
    setBusy(true);
    try {
      const result = await QocApi.memory.importMarkdown(markdown, 'ui');
      await load();
      window.alert(`Imported ${result?.imported ?? 0} fact(s)`);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const extract = async () => {
    setBusy(true);
    try {
      const result = await QocApi.memory.extract(markdown, 'ui', extractTier);
      await load();
      window.alert(`Extracted ${result?.extracted ?? 0} fact(s)`);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const consolidate = async () => {
    setBusy(true);
    try {
      const result = await QocApi.memory.consolidate();
      await load();
      window.alert(`Consolidation: ${result?.factsRetired ?? 0} duplicate fact(s) retired`);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const exportFacts = async () => {
    try {
      const result = await QocApi.memory.exportFacts();
      const blob = new Blob([JSON.stringify(result, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = 'qoc-memory-export.json';
      link.click();
      URL.revokeObjectURL(url);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  };

  return (
    <div style={{ padding: 24, color: '#d4d4d4' }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 6 }}>Memory</h1>
      <p style={{ fontSize: 12, color: '#999', marginBottom: 16 }}>
        Semantic facts scoped to this workspace and user. Retired facts stay in the audit history.
      </p>

      {error && <div style={{ padding: 10, marginBottom: 12, background: '#3a1f1f', border: '1px solid #8b3a3a', borderRadius: 4, color: '#f0ad4e' }}>{error}</div>}

      <div style={{ display: 'flex', gap: 8, marginBottom: 12, flexWrap: 'wrap', alignItems: 'end' }}>
        <input placeholder="Filter entity" value={entity} onChange={(e) => setEntity(e.target.value)} style={{ ...inputStyle, width: 180 }} />
        <input placeholder="Search text" value={text} onChange={(e) => setText(e.target.value)} style={{ ...inputStyle, width: 240 }} />
        <label style={{ fontSize: 12, color: '#999', display: 'flex', alignItems: 'center', gap: 6 }}>
          <input type="checkbox" checked={includeRetired} onChange={(e) => setIncludeRetired(e.target.checked)} />
          Include retired
        </label>
        <button onClick={load} style={{ padding: '6px 14px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Reload</button>
        <button onClick={exportFacts} style={{ padding: '6px 14px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Export</button>
        <button onClick={consolidate} disabled={busy} style={{ padding: '6px 14px', background: '#8e6bbf', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', opacity: busy ? 0.5 : 1 }}>Consolidate</button>
      </div>

      <div style={{ background: '#1e1e1e', border: '1px solid #333', borderRadius: 6, padding: 14, marginBottom: 20, maxWidth: 900 }}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', marginBottom: 10 }}>Add fact</h2>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 8 }}>
          <input placeholder="Entity" value={newEntity} onChange={(e) => setNewEntity(e.target.value)} style={inputStyle} />
          <input placeholder="Relation" value={newRelation} onChange={(e) => setNewRelation(e.target.value)} style={inputStyle} />
          <input placeholder="Value" value={newValue} onChange={(e) => setNewValue(e.target.value)} style={inputStyle} />
          <input placeholder="Provenance (optional)" value={provenance} onChange={(e) => setProvenance(e.target.value)} style={inputStyle} />
          <input placeholder="Tags, comma separated" value={tags} onChange={(e) => setTags(e.target.value)} style={inputStyle} />
        </div>
        <button onClick={create} disabled={busy} style={{ marginTop: 10, padding: '6px 14px', background: '#5cb85c', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', opacity: busy ? 0.5 : 1 }}>Store fact</button>
      </div>

      <div style={{ background: '#1e1e1e', border: '1px solid #333', borderRadius: 6, padding: 14, marginBottom: 20, maxWidth: 900 }}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', marginBottom: 10 }}>Import / Extract</h2>
        <textarea value={markdown} onChange={(e) => setMarkdown(e.target.value)} rows={4} style={{ ...inputStyle, fontFamily: 'monospace', width: '100%' }} />
        <div style={{ display: 'flex', gap: 8, marginTop: 10, alignItems: 'center' }}>
          <button onClick={importMarkdown} disabled={busy} style={{ padding: '6px 14px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Import Markdown</button>
          <select value={extractTier} onChange={(e) => setExtractTier(Number(e.target.value))} style={{ ...inputStyle, width: 120 }}>
            <option value={0}>Tier 0</option>
            <option value={1}>Tier 1 (LLM)</option>
          </select>
          <button onClick={extract} disabled={busy} style={{ padding: '6px 14px', background: '#5bc0de', color: '#000', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Extract</button>
        </div>
      </div>

      <div style={{ background: '#1e1e1e', border: '1px solid #333', borderRadius: 6, overflow: 'hidden', marginBottom: 20 }}>
        <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 12 }}>
          <thead style={{ background: '#252525' }}>
            <tr>
              <th style={{ textAlign: 'left', padding: 8 }}>Entity</th>
              <th style={{ textAlign: 'left', padding: 8 }}>Relation</th>
              <th style={{ textAlign: 'left', padding: 8 }}>Value</th>
              <th style={{ textAlign: 'left', padding: 8 }}>Valid</th>
              <th style={{ textAlign: 'left', padding: 8 }}>Tags</th>
              <th style={{ textAlign: 'left', padding: 8 }}>Confidence</th>
              <th style={{ textAlign: 'left', padding: 8 }}>Actions</th>
            </tr>
          </thead>
          <tbody>
            {facts.map((fact) => (
              <tr key={fact.factId} style={{ borderTop: '1px solid #333' }}>
                <td style={{ padding: 8 }}>{fact.entity}</td>
                <td style={{ padding: 8 }}>{fact.relation}</td>
                <td style={{ padding: 8 }}>{String(fact.value)}</td>
                <td style={{ padding: 8, color: fact.validTo && !fact.validTo.startsWith('+1000000000') ? '#f0ad4e' : '#5cb85c' }}>
                  {fact.validTo && !fact.validTo.startsWith('+1000000000') ? 'retired' : 'active'}
                </td>
                <td style={{ padding: 8, color: '#9cdcfe' }}>{(fact.tags || []).join(', ')}</td>
                <td style={{ padding: 8 }}>{fact.confidence ?? 1}</td>
                <td style={{ padding: 8, display: 'flex', gap: 6 }}>
                  <button onClick={() => retire(fact.factId)} style={{ padding: '3px 8px', background: '#f0ad4e', color: '#000', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Retire</button>
                  <button onClick={() => remove(fact.factId)} style={{ padding: '3px 8px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Delete</button>
                </td>
              </tr>
            ))}
            {facts.length === 0 && (
              <tr><td colSpan={7} style={{ padding: 16, color: '#999' }}>No facts in this scope.</td></tr>
            )}
          </tbody>
        </table>
      </div>

      <div style={{ background: '#1e1e1e', border: '1px solid #333', borderRadius: 6, padding: 14 }}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', marginBottom: 10 }}>Retirement audit</h2>
        {retirements.length === 0 ? <div style={{ color: '#999', fontSize: 12 }}>No retirements.</div> : retirements.map((item) => (
          <div key={item.retirementId} style={{ padding: '6px 0', borderTop: '1px solid #333', fontSize: 12 }}>
            <span style={{ fontFamily: 'monospace', color: '#c084fc' }}>{item.factId}</span>
            <span style={{ color: '#999' }}> · {item.reason || 'retired'}</span>
            {item.supersededBy && <span style={{ color: '#999' }}> → {item.supersededBy}</span>}
          </div>
        ))}
      </div>
    </div>
  );
}
