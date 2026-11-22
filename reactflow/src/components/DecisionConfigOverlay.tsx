import { useEffect, useState } from 'react'

export type DecisionForm = {
  modelName: string
  baseUrl: string
  input: string
  failMode: string
  lowMarginThreshold: number
  questions: DecisionQuestion[]
  outputMapping: { key: string; value: string }[]
}

export type DecisionQuestion = {
  name: string
  type: 'yesno' | 'choice' | 'scale'
  text: string
  // yesno
  yesWhen: string
  noWhen: string
  // choice
  options: { key: string; value: string }[]
  // scale
  levels: string[]
  levelDescriptions: string[]
}

const emptyQuestion = (): DecisionQuestion => ({
  name: '',
  type: 'yesno',
  text: '',
  yesWhen: '',
  noWhen: '',
  options: [{ key: '', value: '' }],
  levels: ['low', 'high'],
  levelDescriptions: ['', ''],
})

export const emptyDecisionForm = (): DecisionForm => ({
  modelName: '',
  baseUrl: '',
  input: '',
  failMode: 'open',
  lowMarginThreshold: 0.3,
  questions: [emptyQuestion()],
  outputMapping: [],
})

// Convert form to mcpArgs JSON
export function formToMcpArgs(form: DecisionForm): Record<string, unknown> {
  const questions = form.questions.map((q) => {
    const base: Record<string, unknown> = { name: q.name, type: q.type, text: q.text }
    if (q.type === 'yesno') {
      if (q.yesWhen) base.yesWhen = q.yesWhen
      if (q.noWhen) base.noWhen = q.noWhen
    } else if (q.type === 'choice') {
      const opts: Record<string, string> = {}
      for (const o of q.options) {
        if (o.key.trim()) opts[o.key.trim()] = o.value.trim() || o.key.trim()
      }
      base.options = opts
    } else if (q.type === 'scale') {
      base.levels = q.levels.filter((l) => l.trim())
      base.levelDescriptions = q.levelDescriptions.filter((d) => d.trim())
    }
    return base
  })

  const outputMapping: Record<string, string> = {}
  for (const om of form.outputMapping) {
    if (om.key.trim() && om.value.trim()) outputMapping[om.key.trim()] = om.value.trim()
  }

  const result: Record<string, unknown> = {
    questions,
    failMode: form.failMode,
  }
  if (form.modelName.trim()) result.modelName = form.modelName.trim()
  if (form.baseUrl.trim()) result.baseUrl = form.baseUrl.trim()
  if (form.input.trim()) result.input = form.input.trim()
  if (form.lowMarginThreshold > 0) result.lowMarginThreshold = form.lowMarginThreshold
  if (Object.keys(outputMapping).length > 0) result.outputMapping = outputMapping
  return result
}

// Convert mcpArgs JSON to form
export function mcpArgsToForm(args: Record<string, unknown> | null | undefined): DecisionForm {
  const a = args || {}
  const form = emptyDecisionForm()
  form.modelName = (a.modelName as string) || ''
  form.baseUrl = (a.baseUrl as string) || ''
  form.input = (a.input as string) || ''
  form.failMode = (a.failMode as string) || 'open'
  form.lowMarginThreshold = (a.lowMarginThreshold as number) || 0.3

  const qs = a.questions as any[]
  if (Array.isArray(qs) && qs.length > 0) {
    form.questions = qs.map((q: any) => {
      const qf = emptyQuestion()
      qf.name = q.name || ''
      qf.type = q.type || 'yesno'
      qf.text = q.text || q.instructions || ''
      qf.yesWhen = q.yesWhen || ''
      qf.noWhen = q.noWhen || ''
      if (q.options && typeof q.options === 'object') {
        qf.options = Object.entries(q.options).map(([k, v]) => ({ key: k, value: String(v) }))
        if (qf.options.length === 0) qf.options = [{ key: '', value: '' }]
      }
      if (Array.isArray(q.levels)) {
        qf.levels = q.levels.map(String)
        while (qf.levels.length < 2) qf.levels.push('')
      }
      if (Array.isArray(q.levelDescriptions)) {
        qf.levelDescriptions = q.levelDescriptions.map(String)
        while (qf.levelDescriptions.length < qf.levels.length) qf.levelDescriptions.push('')
      }
      return qf
    })
  }

  const om = a.outputMapping as Record<string, string>
  if (om && typeof om === 'object') {
    form.outputMapping = Object.entries(om).map(([k, v]) => ({ key: k, value: v }))
  }

  return form
}

interface Props {
  open: boolean
  mcpArgs: Record<string, unknown> | null
  onChange: (args: Record<string, unknown>) => void
  onClose: () => void
}

export function DecisionConfigOverlay({ open, mcpArgs, onChange, onClose }: Props) {
  const [form, setForm] = useState<DecisionForm>(() => mcpArgsToForm(mcpArgs))

  useEffect(() => {
    if (open) setForm(mcpArgsToForm(mcpArgs))
  }, [open, mcpArgs])

  if (!open) return null

  const update = (patch: Partial<DecisionForm>) => setForm((f) => ({ ...f, ...patch }))

  const updateQuestion = (idx: number, patch: Partial<DecisionQuestion>) => {
    setForm((f) => {
      const qs = [...f.questions]
      qs[idx] = { ...qs[idx], ...patch }
      return { ...f, questions: qs }
    })
  }

  const addQuestion = () => update({ questions: [...form.questions, emptyQuestion()] })
  const removeQuestion = (idx: number) => update({ questions: form.questions.filter((_, i) => i !== idx) })

  const handleSave = () => {
    onChange(formToMcpArgs(form))
    onClose()
  }

  return (
    <div style={{ position: 'fixed', inset: 0, background: 'rgba(0,0,0,0.6)', zIndex: 1000, display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
      <div style={{ background: '#2d2d2d', color: '#d4d4d4', padding: 20, borderRadius: 8, width: '90vw', maxWidth: 900, maxHeight: '90vh', overflow: 'auto', border: '1px solid #555' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
          <h3 style={{ margin: 0 }}>Decision Model Config</h3>
          <button onClick={onClose} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer', fontSize: 16 }}>x</button>
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
          <label>Model Name<br />
            <input value={form.modelName} onChange={(e) => update({ modelName: e.target.value })} placeholder="tev1:4b" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
          </label>
          <label>Base URL<br />
            <input value={form.baseUrl} onChange={(e) => update({ baseUrl: e.target.value })} placeholder="http://127.0.0.1:11434" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
          </label>
          <label>Fail Mode<br />
            <select value={form.failMode} onChange={(e) => update({ failMode: e.target.value })} style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }}>
              <option value="open">open (fail-open)</option>
              <option value="closed">closed (fail-closed)</option>
            </select>
          </label>
          <label>Low Margin Threshold<br />
            <input type="number" step="0.05" value={form.lowMarginThreshold} onChange={(e) => update({ lowMarginThreshold: Number(e.target.value) })} style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
          </label>
        </div>

        <label style={{ display: 'block', marginTop: 8 }}>Input Template (optional, defaults to workflow input)<br />
          <textarea value={form.input} onChange={(e) => update({ input: e.target.value })} rows={2} placeholder="${input} or leave blank for workflow input" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
        </label>

        <div style={{ marginTop: 12 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 4 }}>
            <h4 style={{ margin: 0, fontSize: 13 }}>Questions ({form.questions.length})</h4>
            <button onClick={addQuestion} style={{ fontSize: 11, background: '#5cb85c', color: '#fff', border: 'none', borderRadius: 3, cursor: 'pointer', padding: '2px 8px' }}>+ Add Question</button>
          </div>
          {form.questions.map((q, idx) => (
            <div key={idx} style={{ border: '1px solid #444', borderRadius: 4, padding: 8, marginBottom: 8, background: '#252525' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 4 }}>
                <span style={{ fontSize: 12, color: '#5bc0de' }}>Question {idx + 1}</span>
                {form.questions.length > 1 && (
                  <button onClick={() => removeQuestion(idx)} style={{ fontSize: 10, background: '#d9534f', color: '#fff', border: 'none', borderRadius: 3, cursor: 'pointer', padding: '0 6px' }}>remove</button>
                )}
              </div>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6 }}>
                <label style={{ fontSize: 12 }}>Name<br />
                  <input value={q.name} onChange={(e) => updateQuestion(idx, { name: e.target.value })} placeholder="sentiment" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
                </label>
                <label style={{ fontSize: 12 }}>Type<br />
                  <select value={q.type} onChange={(e) => updateQuestion(idx, { type: e.target.value as any })} style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }}>
                    <option value="yesno">Yes/No</option>
                    <option value="choice">Choice</option>
                    <option value="scale">Scale</option>
                  </select>
                </label>
              </div>
              <label style={{ display: 'block', fontSize: 12, marginTop: 4 }}>Question Text<br />
                <textarea value={q.text} onChange={(e) => updateQuestion(idx, { text: e.target.value })} rows={2} placeholder="What is the sentiment?" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
              </label>

              {q.type === 'yesno' && (
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6, marginTop: 4 }}>
                  <label style={{ fontSize: 12 }}>Yes When<br />
                    <input value={q.yesWhen} onChange={(e) => updateQuestion(idx, { yesWhen: e.target.value })} placeholder="positive sentiment" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
                  </label>
                  <label style={{ fontSize: 12 }}>No When<br />
                    <input value={q.noWhen} onChange={(e) => updateQuestion(idx, { noWhen: e.target.value })} placeholder="negative sentiment" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
                  </label>
                </div>
              )}

              {q.type === 'choice' && (
                <div style={{ marginTop: 4 }}>
                  <div style={{ fontSize: 11, color: '#999', marginBottom: 2 }}>Options (key = value returned, value = description for model)</div>
                  {q.options.map((o, oi) => (
                    <div key={oi} style={{ display: 'flex', gap: 4, marginBottom: 2 }}>
                      <input value={o.key} onChange={(e) => {
                        const opts = [...q.options]; opts[oi] = { ...opts[oi], key: e.target.value }; updateQuestion(idx, { options: opts })
                      }} placeholder="key" style={{ flex: 1, background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
                      <input value={o.value} onChange={(e) => {
                        const opts = [...q.options]; opts[oi] = { ...opts[oi], value: e.target.value }; updateQuestion(idx, { options: opts })
                      }} placeholder="description" style={{ flex: 2, background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
                      {q.options.length > 1 && (
                        <button onClick={() => {
                          const opts = q.options.filter((_, i) => i !== oi); updateQuestion(idx, { options: opts })
                        }} style={{ fontSize: 10, background: '#d9534f', color: '#fff', border: 'none', borderRadius: 3, cursor: 'pointer', padding: '0 4px' }}>−</button>
                      )}
                    </div>
                  ))}
                  <button onClick={() => updateQuestion(idx, { options: [...q.options, { key: '', value: '' }] })} style={{ fontSize: 10, background: '#5cb85c', color: '#fff', border: 'none', borderRadius: 3, cursor: 'pointer', padding: '2px 8px', marginTop: 2 }}>+ Add Option</button>
                </div>
              )}

              {q.type === 'scale' && (
                <div style={{ marginTop: 4 }}>
                  <div style={{ fontSize: 11, color: '#999', marginBottom: 2 }}>Levels (one per line)</div>
                  <textarea value={q.levels.join('\n')} onChange={(e) => updateQuestion(idx, { levels: e.target.value.split('\n') })} rows={3} placeholder="low\nmedium\nhigh" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
                  <div style={{ fontSize: 11, color: '#999', marginTop: 4, marginBottom: 2 }}>Level Descriptions (one per line, optional)</div>
                  <textarea value={q.levelDescriptions.join('\n')} onChange={(e) => updateQuestion(idx, { levelDescriptions: e.target.value.split('\n') })} rows={3} placeholder="Low confidence\nMedium confidence\nHigh confidence" style={{ width: '100%', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
                </div>
              )}
            </div>
          ))}
        </div>

        <div style={{ marginTop: 12 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 4 }}>
            <h4 style={{ margin: 0, fontSize: 13 }}>Output Mapping ({form.outputMapping.length})</h4>
            <button onClick={() => update({ outputMapping: [...form.outputMapping, { key: '', value: '' }] })} style={{ fontSize: 11, background: '#5cb85c', color: '#fff', border: 'none', borderRadius: 3, cursor: 'pointer', padding: '2px 8px' }}>+ Add Mapping</button>
          </div>
          {form.outputMapping.map((om, idx) => (
            <div key={idx} style={{ display: 'flex', gap: 4, marginBottom: 2 }}>
              <input value={om.key} onChange={(e) => {
                const oms = [...form.outputMapping]; oms[idx] = { ...oms[idx], key: e.target.value }; update({ outputMapping: oms })
              }} placeholder="question name" style={{ flex: 1, background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
              <span style={{ color: '#999', alignSelf: 'center' }}>→</span>
              <input value={om.value} onChange={(e) => {
                const oms = [...form.outputMapping]; oms[idx] = { ...oms[idx], value: e.target.value }; update({ outputMapping: oms })
              }} placeholder="state variable" style={{ flex: 1, background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555' }} />
              <button onClick={() => update({ outputMapping: form.outputMapping.filter((_, i) => i !== idx) })} style={{ fontSize: 10, background: '#d9534f', color: '#fff', border: 'none', borderRadius: 3, cursor: 'pointer', padding: '0 6px' }}>−</button>
            </div>
          ))}
          <div style={{ fontSize: 11, color: '#666', marginTop: 2 }}>Maps question names to workflow state variables. If empty, question names are used as state keys.</div>
        </div>

        <div style={{ marginTop: 12, display: 'flex', gap: 8, justifyContent: 'flex-end' }}>
          <button onClick={handleSave} style={{ padding: '6px 14px', background: '#5cb85c', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Save</button>
          <button onClick={onClose} style={{ padding: '6px 14px', background: '#555', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer' }}>Cancel</button>
        </div>
      </div>
    </div>
  )
}