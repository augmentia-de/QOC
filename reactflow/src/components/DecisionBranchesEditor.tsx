import { useState, useEffect } from 'react'

type Branch = { branchId?: string; condition?: string; target?: string }

export function DecisionBranchesEditor({ node, onUpdate }: { node: any; onUpdate: (nodeId: string, patch: Record<string, unknown>) => void }) {
  const [branches, setBranches] = useState<Branch[]>([])
  const [defaultTarget, setDefaultTarget] = useState('')

  useEffect(() => {
    const b = Array.isArray(node?.data?.branches) ? node.data.branches : []
    setBranches(b.map((x: any) => ({ branchId: x?.branchId || '', condition: x?.condition || '', target: x?.target || '' })))
    setDefaultTarget(node?.data?.defaultTarget || '')
  }, [node?.id])

  const commit = (next: Branch[], dt: string) => {
    setBranches(next)
    setDefaultTarget(dt)
    onUpdate(node.id, { branches: next.map((b) => ({ branchId: b.branchId || '', condition: b.condition || '', target: b.target || '' })), defaultTarget: dt })
  }

  const addBranch = () => commit([...branches, { branchId: `b${branches.length + 1}`, condition: '', target: '' }], defaultTarget)
  const removeBranch = (i: number) => commit(branches.filter((_, idx) => idx !== i), defaultTarget)
  const updateBranch = (i: number, field: keyof Branch, value: string) => {
    const next = branches.map((b, idx) => (idx === i ? { ...b, [field]: value } : b))
    commit(next, defaultTarget)
  }

  const inputStyle = { width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, padding: '2px 4px', fontSize: 11 }

  return (
    <div style={{ marginTop: 8, borderTop: '1px solid #444', paddingTop: 8 }}>
      <h3 style={{ fontSize: 12, marginBottom: 6, color: '#5bc0de' }}>Decision Branches</h3>
      {branches.map((b, i) => (
        <div key={i} style={{ border: '1px solid #333', borderRadius: 4, padding: 6, marginBottom: 6, background: '#1a1a1a' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
            <span style={{ fontSize: 10, color: '#888' }}>Branch {i + 1}</span>
            <button onClick={() => removeBranch(i)} style={{ background: '#c0392b', color: '#fff', border: 'none', borderRadius: 3, padding: '0 6px', fontSize: 10, cursor: 'pointer' }}>×</button>
          </div>
          <label style={{ display: 'block', fontSize: 10, color: '#999', marginBottom: 2 }}>branchId</label>
          <input value={b.branchId || ''} onChange={(e) => updateBranch(i, 'branchId', e.target.value)} style={inputStyle} />
          <label style={{ display: 'block', fontSize: 10, color: '#999', marginBottom: 2, marginTop: 4 }}>condition</label>
          <input value={b.condition || ''} onChange={(e) => updateBranch(i, 'condition', e.target.value)} placeholder='n_contracts.output.outcome == "CONTRACT_DEFINED"' style={inputStyle} />
          <label style={{ display: 'block', fontSize: 10, color: '#999', marginBottom: 2, marginTop: 4 }}>target (node id)</label>
          <input value={b.target || ''} onChange={(e) => updateBranch(i, 'target', e.target.value)} style={inputStyle} />
        </div>
      ))}
      <button onClick={addBranch} style={{ background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, padding: '2px 8px', fontSize: 11, cursor: 'pointer', marginBottom: 6 }}>+ Branch</button>
      <label style={{ display: 'block', fontSize: 10, color: '#999', marginBottom: 2 }}>defaultTarget</label>
      <input value={defaultTarget} onChange={(e) => commit(branches, e.target.value)} style={inputStyle} />
      <p style={{ fontSize: 9, color: '#666', marginTop: 6 }}>
        Hinweis: Die Edges vom Decision-Node muessen dieselben Conditions tragen, sonst routet der Runner anhand der Edges.
      </p>
    </div>
  )
}