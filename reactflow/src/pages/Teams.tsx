import { useCallback, useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Sessions, Teams, Workspace } from '../services/qocApi'
import { useUiMode } from '../uiMode'
import { ConfirmDialog } from '../components/ConfirmDialog'
import {
  answersCoverAsks,
  buildTeamSpec,
  previewVerdict,
  teamLabel,
  type PackView,
  type TeamPreviewResult,
  type TeamSpecForm,
} from './teamsForm'

interface TeamSummary {
  id: string
  name?: string
  description?: string
  memberCount?: number
  leadAgentId?: string
}

interface TeamDetailView {
  id: string
  name?: string
  description?: string
  leadAgentId?: string
  members?: Array<{ agentId?: string; role?: string; lead?: boolean }>
  policy?: { routingMode?: string; hiringMode?: string }
  createdAt?: string
}

interface HireEntry {
  hireId: string
  name?: string
  role?: string
  instructions?: string
  status?: string
  proposedBy?: string
  createdAt?: string
}

interface TeamResult {
  teamId: string
  creationId: string
  createdAgentIds?: string[]
  createdSkillIds?: string[]
  createdRoutineIds?: string[]
}

const inp = { padding: '6px 10px', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, fontSize: 13 }
const btn = (bg: string, disabled = false): React.CSSProperties => ({
  padding: '6px 14px', background: disabled ? '#333' : bg, color: disabled ? '#777' : '#fff',
  border: 'none', borderRadius: 4, cursor: disabled ? 'not-allowed' : 'pointer', fontSize: 13,
})

/** Minimal RFC 4122 v4 uuid for the Idempotency-Key (secure contexts included). */
function uuid(): string {
  const c = globalThis.crypto
  if (c && typeof c.randomUUID === 'function') return c.randomUUID()
  const bytes = new Uint8Array(16)
  if (c && typeof c.getRandomValues === 'function') c.getRandomValues(bytes)
  else for (let i = 0; i < 16; i++) bytes[i] = Math.floor(Math.random() * 256)
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0'))
  return `${hex.slice(0, 4).join('')}-${hex.slice(4, 6).join('')}-${hex.slice(6, 8).join('')}-${hex.slice(8, 10).join('')}-${hex.slice(10, 16).join('')}`
}

/** Backend contract: `ProjectId.parse` only accepts `prj_` + 64 hex chars. */
const PROJECT_ID_PATTERN = /^prj_[0-9a-f]{64}$/

/**
 * Deterministic fallback for hosts without any session project. The
 * workspace endpoint returns a freshly random id per call while no session
 * exists; a random id would scatter teams over phantom projects.
 */
const FALLBACK_PROJECT_ID = 'prj_' + '0123456789abcdef'.repeat(4)

function validProjectId(raw: unknown): string | null {
  return typeof raw === 'string' && PROJECT_ID_PATTERN.test(raw) ? raw : null
}

export default function TeamsPage() {
  const navigate = useNavigate()
  const { isExpert } = useUiMode()

  const [teams, setTeams] = useState<TeamSummary[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  // Wizard state: pack → asks → preview → apply.
  const [packId, setPackId] = useState('coding-team')
  const [pack, setPack] = useState<PackView | null>(null)
  const [packError, setPackError] = useState('')
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [answers, setAnswers] = useState<Record<string, string>>({})
  const [names, setNames] = useState<Record<string, string>>({})
  const [preview, setPreview] = useState<TeamPreviewResult | null>(null)
  const [busy, setBusy] = useState<'pack' | 'preview' | 'apply' | 'undo' | 'hire' | null>(null)
  const [created, setCreated] = useState<TeamResult | null>(null)

  // Detail state per selected team.
  const [detail, setDetail] = useState<TeamDetailView | null>(null)
  const [detailError, setDetailError] = useState('')
  const [hires, setHires] = useState<HireEntry[]>([])
  const [undoTarget, setUndoTarget] = useState<{ teamId: string; creationId: string } | null>(null)

  // Project of the new team: the engine derives one per workspace
  // (`location.project.id` of GET /api/workspace) once a session exists.
  // Without sessions the endpoint invents a new id per call, so the
  // deterministic fallback keeps the wizard usable and stable.
  const [projectId, setProjectId] = useState(FALLBACK_PROJECT_ID)
  useEffect(() => {
    let cancelled = false
    void (async () => {
      try {
        const [workspace, sessions] = await Promise.all([Workspace.get(), Sessions.list()])
        const hasSessions = Array.isArray(sessions?.data) && sessions.data.length > 0
        if (cancelled || !hasSessions) return
        const derived = validProjectId(workspace?.location?.project?.id)
        if (derived) setProjectId(derived)
      } catch { /* fallback stays: constant and format-valid */ }
    })()
    return () => { cancelled = true }
  }, [])

  const loadTeams = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const list = await Teams.list()
      setTeams(Array.isArray(list) ? list : [])
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
      setTeams([])
    } finally {
      setLoading(false)
    }
  }, [])

  const loadDetail = useCallback(async (teamId: string) => {
    setDetailError('')
    try {
      const view = await Teams.get(teamId)
      setDetail(view as TeamDetailView)
      try {
        const pending = await Teams.hires(teamId)
        setHires(Array.isArray(pending) ? pending : [])
      } catch {
        setHires([])
      }
    } catch (e) {
      setDetail(null)
      setDetailError(e instanceof Error ? e.message : String(e))
    }
  }, [])

  useEffect(() => { void loadTeams() }, [loadTeams])

  const loadPack = async (id: string) => {
    const clean = id.trim()
    if (!clean) { setPack(null); setPackError(''); return }
    setBusy('pack')
    setPackError('')
    try {
      const view = await Teams.pack(clean) as PackView
      setPack(view)
      setAnswers({})
      if (!name.trim()) setName(view.label || view.id)
    } catch (e) {
      setPack(null)
      setPackError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(null)
    }
  }

  const form = (): TeamSpecForm => ({
    projectId,
    name,
    description,
    packId,
    answers,
    names,
    members: [],
    workspaceHint: pack?.workspaceHint || '',
  })

  const runPreview = async () => {
    setBusy('preview')
    setCreated(null)
    try {
      const result = await Teams.preview(buildTeamSpec(form()))
      setPreview(result as TeamPreviewResult)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
      setPreview(null)
    } finally {
      setBusy(null)
    }
  }

  const apply = async () => {
    setBusy('apply')
    setError('')
    try {
      const result = await Teams.create(buildTeamSpec(form()), uuid()) as TeamResult
      setCreated(result)
      setPreview(null)
      await loadTeams()
      await loadDetail(result.teamId)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(null)
    }
  }

  const undoCreation = async () => {
    if (!undoTarget) return
    setBusy('undo')
    setError('')
    try {
      await Teams.undo(undoTarget.teamId, undoTarget.creationId)
      setCreated(null)
      setUndoTarget(null)
      setDetail(null)
      await loadTeams()
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(null)
    }
  }

  const openTeamChat = async (teamId: string) => {
    try {
      const session = await Teams.openSession(teamId)
      const sessionId = typeof session?.sessionId === 'string' ? session.sessionId : ''
      if (!sessionId) throw new Error('keine Session-ID erhalten')
      localStorage.setItem('qoc.sessionId', sessionId)
      navigate('/chat')
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
  }

  const decideHire = async (hireId: string, accept: boolean) => {
    setBusy('hire')
    try {
      await Teams.decideHire(hireId, accept)
      if (detail) await loadDetail(detail.id)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(null)
    }
  }

  const verdict = previewVerdict(preview)
  const canApply = preview !== null && verdict.blockers.length === 0 && verdict.approval === null

  return (
    <div style={{ padding: 24, color: '#d4d4d4', maxWidth: 980, margin: '0 auto' }}>
      <h1 style={{ fontSize: 22, color: '#5bc0de', marginBottom: 4 }}>Teams</h1>
      <p style={{ color: '#999', fontSize: 13, marginBottom: 16 }}>
        Teams aus Packs anlegen, Mitglieder einsehen und Team-Chats starten. Preview zeigt, was apply erstellt.
      </p>

      {error ? <div style={{ padding: 10, marginBottom: 12, background: '#3a1f1f', border: '1px solid #8b3a3a', borderRadius: 4, color: '#ffb4b4' }}>{error}</div> : null}

      <div style={{ display: 'grid', gap: 8, marginBottom: 24 }}>
        {loading ? <p style={{ color: '#999' }}>Lade Teams…</p>
          : teams.length === 0 ? <p style={{ color: '#999' }}>Noch kein Team. Unten aus einem Pack anlegen.</p>
            : teams.map((team) => (
              <div key={team.id} style={{ padding: 12, background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                <div>
                  <strong>{teamLabel({ name: team.name, id: team.id })}</strong>
                  {team.description ? <span style={{ color: '#999', marginLeft: 8, fontSize: 12 }}>{team.description}</span> : null}
                  <div style={{ fontSize: 11, color: '#777', marginTop: 4 }}>
                    {team.memberCount ?? 0} Mitglieder
                    {isExpert && team.leadAgentId ? ` · Lead ${String(team.leadAgentId).slice(0, 12)}…` : ''}
                    {isExpert ? ` · ${team.id}` : ''}
                  </div>
                </div>
                <div style={{ display: 'flex', gap: 6 }}>
                  <button onClick={() => void openTeamChat(team.id)} style={btn('#337ab7')}>Chat öffnen</button>
                  <button onClick={() => void loadDetail(team.id)} style={btn('#555')}>Detail</button>
                </div>
              </div>
            ))}
      </div>

      <div style={{ background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', padding: 16, marginBottom: 16 }}>
        <h2 style={{ fontSize: 14, color: '#5bc0de', margin: '0 0 10px' }}>Team anlegen</h2>
        <div style={{ display: 'flex', gap: 8, marginBottom: 12, flexWrap: 'wrap' }}>
          <input value={packId} onChange={(e) => setPackId(e.target.value)} placeholder="Pack-ID (z. B. coding-team)" style={{ ...inp, flex: '1 1 240px' }} />
          <button onClick={() => void loadPack(packId)} disabled={busy === 'pack' || !packId.trim()} style={btn('#27ae60', busy === 'pack' || !packId.trim())}>
            {busy === 'pack' ? 'Lädt…' : 'Pack laden'}
          </button>
        </div>
        {packError ? <div style={{ color: '#f85149', fontSize: 12, marginBottom: 8 }}>Pack nicht ladbar: {packError}</div> : null}
        {pack && (
          <div style={{ marginBottom: 12 }}>
            <div style={{ fontSize: 13, marginBottom: 2 }}><strong>{pack.label}</strong>{pack.version ? <span style={{ color: '#777' }}> ({pack.version})</span> : null}</div>
            {pack.description ? <div style={{ color: '#999', fontSize: 12, marginBottom: 6 }}>{pack.description}</div> : null}
            <div style={{ fontSize: 12, color: '#aaa' }}>
              Slots: {pack.agents.map((slot) => `${slot.name}${slot.lead ? ' (Lead)' : ''}`).join(', ')}
              {pack.skillCount ? ` · ${pack.skillCount} Skill(s)` : ''}
              {pack.routineCount ? ` · ${pack.routineCount} Routine(s)` : ''}
            </div>
          </div>
        )}
        <div style={{ display: 'grid', gap: 8, marginBottom: 12 }}>
          <label style={{ fontSize: 12, color: '#999' }}>Name<input value={name} onChange={(e) => setName(e.target.value)} style={{ ...inp, display: 'block', marginTop: 2 }} /></label>
          <label style={{ fontSize: 12, color: '#999' }}>Beschreibung (optional)<input value={description} onChange={(e) => setDescription(e.target.value)} style={{ ...inp, display: 'block', marginTop: 2 }} /></label>
          {pack?.asks.map((ask) => (
            <label key={ask.id} style={{ fontSize: 12, color: '#999' }}>
              {ask.label || ask.id}{ask.example ? <span style={{ color: '#666' }}> (z. B. {ask.example})</span> : null}
              <input value={answers[ask.id] || ''} onChange={(e) => setAnswers((prev) => ({ ...prev, [ask.id]: e.target.value }))} style={{ ...inp, display: 'block', marginTop: 2 }} />
            </label>
          ))}
          {isExpert && pack && pack.agents.map((slot) => (
            <label key={slot.slot} style={{ fontSize: 12, color: '#999' }}>
              Name für Slot „{slot.slot}“ (Standard: {slot.name})
              <input value={names[slot.slot] || ''} onChange={(e) => setNames((prev) => ({ ...prev, [slot.slot]: e.target.value }))} placeholder={slot.name} style={{ ...inp, display: 'block', marginTop: 2 }} />
            </label>
          ))}
        </div>
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          <button onClick={() => void runPreview()} disabled={busy !== null || !name.trim()} style={btn('#f0ad4e', busy !== null || !name.trim())}>
            {busy === 'preview' ? 'Prüft…' : 'Vorschau'}
          </button>
          <button onClick={() => void apply()} disabled={!canApply || busy !== null} style={btn('#27ae60', !canApply || busy !== null)} title={canApply ? '' : 'Zuerst eine fehlerfreie Vorschau'}>
            {busy === 'apply' ? 'Legt an…' : 'Anlegen'}
          </button>
          {pack && !answersCoverAsks(pack, answers) ? <span style={{ fontSize: 11, color: '#f0ad4e', alignSelf: 'center' }}>Offene Fragen beantworten.</span> : null}
        </div>
        {preview && (
          <div style={{ marginTop: 12, padding: 10, background: '#161616', border: '1px solid #333', borderRadius: 4, fontSize: 12 }}>
            <div style={{ marginBottom: 4 }}><strong>{verdict.agentCount}</strong> Agent(en) geplant</div>
            {verdict.blockers.length > 0 ? (
              <div style={{ color: '#f85149', whiteSpace: 'pre-wrap' }}>Blockiert:{'\n'}{verdict.blockers.join('\n')}</div>
            ) : <div style={{ color: '#5cb85c' }}>Keine Fehler. Apply erstellt das Team.</div>}
            {verdict.warnings.map((warning) => <div key={warning} style={{ color: '#f0ad4e' }}>Hinweis: {warning}</div>)}
            {verdict.approval ? <div style={{ color: '#f0ad4e', marginTop: 4 }}>Apply wird abgelehnt: {verdict.approval}</div> : null}
            {isExpert ? <pre style={{ marginTop: 6, fontSize: 10, color: '#888', overflow: 'auto', maxHeight: 160 }}>{JSON.stringify(preview, null, 2)}</pre> : null}
          </div>
        )}
        {created && (
          <div style={{ marginTop: 12, padding: 10, background: '#0b1a12', border: '1px solid #1f3a2a', borderRadius: 4, fontSize: 12 }}>
            <div style={{ color: '#5cb85c', marginBottom: 4 }}>Team angelegt ({created.createdAgentIds?.length ?? 0} Agenten).</div>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
              <button onClick={() => void openTeamChat(created.teamId)} style={btn('#337ab7')}>Chat öffnen</button>
              <button onClick={() => setUndoTarget({ teamId: created.teamId, creationId: created.creationId })} style={btn('#c0392b')}>Rückgängig</button>
              {isExpert ? <span style={{ color: '#777', fontSize: 11 }}>creation: {created.creationId}</span> : null}
            </div>
          </div>
        )}
      </div>

      {detail && (
        <div style={{ background: '#1e1e1e', borderRadius: 6, border: '1px solid #333', padding: 16 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
            <h2 style={{ fontSize: 14, color: '#5bc0de', margin: 0 }}>{teamLabel({ name: detail.name, id: detail.id })}</h2>
            <button onClick={() => setDetail(null)} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer', fontSize: 16 }}>×</button>
          </div>
          {detail.description ? <p style={{ color: '#999', fontSize: 12, marginTop: 0 }}>{detail.description}</p> : null}
          <div style={{ fontSize: 12, display: 'grid', gap: 4, marginBottom: 10 }}>
            {(detail.members || []).map((member, index) => (
              <div key={`${member.agentId}-${index}`}>
                <span style={{ color: member.lead ? '#f0ad4e' : '#d4d4d4' }}>{member.role || 'Mitglied'}</span>
                {member.lead ? <span style={{ color: '#f0ad4e' }}> · Lead</span> : null}
                {isExpert && member.agentId ? <span style={{ color: '#666', fontFamily: 'monospace' }}> · {member.agentId}</span> : null}
              </div>
            ))}
          </div>
          <div style={{ fontSize: 11, color: '#777', marginBottom: 10 }}>
            Routing: {detail.policy?.routingMode || 'auto'} · Hiring: {detail.policy?.hiringMode || 'ask'}
          </div>
          <div style={{ borderTop: '1px solid #333', paddingTop: 10 }}>
            <h3 style={{ fontSize: 12, color: '#5bc0de', margin: '0 0 6px' }}>Offene Einstellungen ({hires.length})</h3>
            {hires.length === 0 ? <p style={{ color: '#999', fontSize: 12, margin: 0 }}>Keine offenen Vorschläge.</p> : hires.map((hire) => (
              <div key={hire.hireId} style={{ padding: 8, border: '1px solid #333', borderRadius: 4, marginBottom: 6, fontSize: 12 }}>
                <strong>{hire.name || 'Agent'}</strong>
                {hire.role ? <span style={{ color: '#999' }}> · {hire.role}</span> : null}
                {hire.instructions ? <div style={{ color: '#888', marginTop: 2 }}>{hire.instructions}</div> : null}
                {isExpert ? <div style={{ color: '#555', fontFamily: 'monospace', fontSize: 10, marginTop: 2 }}>{hire.hireId}</div> : null}
                <div style={{ display: 'flex', gap: 6, marginTop: 6 }}>
                  <button onClick={() => void decideHire(hire.hireId, true)} disabled={busy === 'hire'} style={btn('#27ae60', busy === 'hire')}>Annehmen</button>
                  <button onClick={() => void decideHire(hire.hireId, false)} disabled={busy === 'hire'} style={btn('#c0392b', busy === 'hire')}>Ablehnen</button>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}
      {detailError ? <div style={{ color: '#f85149', fontSize: 12, marginTop: 8 }}>Detail nicht ladbar: {detailError}</div> : null}

      <ConfirmDialog
        message={undoTarget ? 'Team-Erstellung rückgängig machen? Beide erstellten Agenten ohne neue Arbeit werden entfernt, Sessions archiviert.' : null}
        onConfirm={() => { void undoCreation() }}
        onCancel={() => setUndoTarget(null)}
      />
    </div>
  )
}
