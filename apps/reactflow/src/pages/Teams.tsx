import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Sessions, Teams, Workspace } from '../services/qocApi'
import { useUiMode } from '../uiMode'
import { ConfirmDialog } from '../components/ConfirmDialog'
import { DeleteTeamDialog, type DeleteTeamTarget } from '../components/DeleteTeamDialog'
import {
  answersCoverAsks,
  buildTeamSpec,
  DEFAULT_SLOT_TOOLS,
  membersAreComplete,
  nextApplyKey,
  parseTools,
  previewVerdict,
  teamLabel,
  type AgentOption,
  type PackView,
  type SlotEdit,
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
  projectId?: string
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
  const [slotEdits, setSlotEdits] = useState<Record<string, SlotEdit>>({})
  const [preview, setPreview] = useState<TeamPreviewResult | null>(null)
  const [busy, setBusy] = useState<'pack' | 'preview' | 'apply' | 'undo' | 'hire' | 'member' | 'delete' | null>(null)
  const [created, setCreated] = useState<TeamResult | null>(null)
  const [notice, setNotice] = useState('')
  // Idempotency-Key of the current wizard spec; reused until the spec changes
  // and cleared after a successful apply.
  const applyKey = useRef<{ spec: string; key: string } | null>(null)
  // Inline editor for one member (prompt + tools), also for pack agents.
  const [memberEdit, setMemberEdit] = useState<{ agentId: string; name: string; prompt: string; tools: string } | null>(null)

  // Detail state per selected team.
  const [detail, setDetail] = useState<TeamDetailView | null>(null)
  const [detailError, setDetailError] = useState('')
  const [hires, setHires] = useState<HireEntry[]>([])
  const [undoTarget, setUndoTarget] = useState<{ teamId: string; creationId: string } | null>(null)
  const [deleteTarget, setDeleteTarget] = useState<DeleteTeamTarget | null>(null)

  // Project of the new team: the engine derives one per workspace
  // (`location.project.id` of GET /api/workspace) once a session exists.
  // Without sessions the endpoint invents a new id per call, so the
  // deterministic fallback keeps the wizard usable and stable.
  const [projectId, setProjectId] = useState(FALLBACK_PROJECT_ID)

  // Member mode: catalogue candidates for the current project. Loaded once
  // per project when the picker opens; tools and persistence come from the
  // host, never from the team spec.
  type WizardMode = 'pack' | 'existing'
  const [mode, setMode] = useState<WizardMode>('pack')
  const [options, setOptions] = useState<AgentOption[] | null>(null)
  const [optionsError, setOptionsError] = useState('')
  const [selection, setSelection] = useState<Record<string, { role: string; lead: boolean }>>({})
  const [detailOptions, setDetailOptions] = useState<AgentOption[]>([])

  const loadOptions = useCallback(async (project: string) => {
    setOptionsError('')
    try {
      const list = await Teams.agents(project)
      setOptions(Array.isArray(list) ? list : [])
    } catch (e) {
      setOptions([])
      setOptionsError(e instanceof Error ? e.message : String(e))
    }
  }, [])

  const switchMode = (next: WizardMode) => {
    setMode(next)
    if (next === 'existing' && options === null) void loadOptions(projectId)
  }

  useEffect(() => {
    let cancelled = false
    void (async () => {
      try {
        const [workspace, sessions] = await Promise.all([Workspace.get(), Sessions.list()])
        const hasSessions = Array.isArray(sessions?.data) && sessions.data.length > 0
        if (cancelled || !hasSessions) return
        const derived = validProjectId(workspace?.location?.project?.id)
        if (derived && derived !== projectId) {
          setProjectId(derived)
          // Candidates belong to one project; a different project needs a
          // fresh list and a clean selection.
          setOptions(null)
          setSelection({})
          setOptionsError('')
        }
      } catch { /* fallback stays: constant and format-valid */ }
    })()
    return () => { cancelled = true }
  }, [projectId])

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
      // Join members with their catalogue entries: names, tools and the
      // persistence flag decide between the agent-editor link and the
      // session-local hint.
      const project = typeof (view as TeamDetailView)?.projectId === 'string' ? (view as TeamDetailView).projectId : ''
      if (project) {
        try {
          const list = await Teams.agents(project)
          setDetailOptions(Array.isArray(list) ? list : [])
        } catch { setDetailOptions([]) }
      } else {
        setDetailOptions([])
      }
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
      const edits: Record<string, SlotEdit> = {}
      for (const slot of view.agents || []) {
        edits[slot.slot] = {
          prompt: slot.persona || '',
          tools: DEFAULT_SLOT_TOOLS.join(', '),
        }
      }
      setSlotEdits(edits)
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
    packId: mode === 'pack' ? packId : '',
    answers,
    names,
    members: mode === 'existing'
      ? Object.entries(selection).map(([agentId, value]) => ({ agentId, role: value.role, lead: value.lead }))
      : [],
    workspaceHint: mode === 'pack' ? (pack?.workspaceHint || '') : '',
    slotEdits: mode === 'pack' ? slotEdits : {},
  })

  const toggleMember = (option: AgentOption, selected: boolean) => {
    setSelection((prev) => {
      const next = { ...prev }
      if (selected) next[option.id] = { role: option.role || option.name, lead: false }
      else delete next[option.id]
      return next
    })
  }
  const setMemberRole = (id: string, role: string) => {
    setSelection((prev) => (prev[id] ? { ...prev, [id]: { ...prev[id], role } } : prev))
  }
  /** Lead is exclusive: naming one clears every other row. */
  const setMemberLead = (id: string, lead: boolean) => {
    setSelection((prev) => {
      const next: Record<string, { role: string; lead: boolean }> = {}
      for (const [key, value] of Object.entries(prev)) next[key] = { role: value.role, lead: false }
      if (lead && next[id]) next[id] = { ...next[id], lead: true }
      return next
    })
  }

  const spec = buildTeamSpec(form())
  const specMembers = Array.isArray(spec.members) ? spec.members as { agentId: string; role: string; lead?: boolean }[] : []
  const membersReady = membersAreComplete(specMembers)
  const canPreview = mode === 'pack' ? name.trim() !== '' : membersReady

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
      const currentSpec = buildTeamSpec(form())
      // A fresh key per click would defeat idempotency: the second click
      // creates another team that collides with the name index.
      const key = nextApplyKey(applyKey.current, JSON.stringify(currentSpec), uuid)
      applyKey.current = key
      const result = await Teams.create(currentSpec, key.key) as TeamResult
      applyKey.current = null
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

  const saveMember = async () => {
    if (!memberEdit || !detail) return
    setBusy('member')
    try {
      await Teams.updateMember(detail.id, memberEdit.agentId, {
        prompt: memberEdit.prompt,
        tools: parseTools(memberEdit.tools),
      })
      setMemberEdit(null)
      await loadDetail(detail.id)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(null)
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

  const openDeleteTeam = () => {
    if (!detail) return
    setNotice('')
    setDeleteTarget({
      id: detail.id,
      name: teamLabel({ name: detail.name, id: detail.id }),
      agents: (detail.members || [])
        .filter((member) => !!member.agentId)
        .map((member) => {
          const option = detailOptions.find((candidate) => candidate.id === member.agentId)
          return { id: member.agentId!, name: option?.name, role: member.role, lead: member.lead }
        }),
    })
  }

  const deleteTeam = async (deleteAgents: boolean) => {
    if (!deleteTarget) return
    setBusy('delete')
    setError('')
    setNotice('')
    try {
      const result = await Teams.remove(deleteTarget.id, deleteAgents) as {
        deletedAgentIds?: string[]
        keptAgentIds?: string[]
      }
      setDeleteTarget(null)
      setDetail(null)
      setCreated(null)
      await loadTeams()
      const removed = result?.deletedAgentIds?.length ?? 0
      const kept = result?.keptAgentIds?.length ?? 0
      setNotice(deleteAgents
        ? `Team gelöscht. ${removed} Agent(en) entfernt${kept > 0 ? `, ${kept} behalten (keine Berechtigung oder noch im Einsatz)` : ''}.`
        : 'Team gelöscht. Die Agenten bleiben im Katalog.')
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
        Teams aus Packs oder bestehenden Agenten anlegen, Mitglieder einsehen und Team-Chats starten. Preview zeigt, was apply erstellt.
      </p>

      {error ? <div style={{ padding: 10, marginBottom: 12, background: '#3a1f1f', border: '1px solid #8b3a3a', borderRadius: 4, color: '#ffb4b4' }}>{error}</div> : null}
      {notice ? <div style={{ padding: 10, marginBottom: 12, background: '#12281a', border: '1px solid #2a5a3a', borderRadius: 4, color: '#9fdfb0' }}>{notice}</div> : null}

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
        <div style={{ display: 'flex', gap: 6, marginBottom: 12 }}>
          <button onClick={() => switchMode('pack')} style={btn(mode === 'pack' ? '#4f8cff' : '#555')}>Aus Pack</button>
          <button onClick={() => switchMode('existing')} style={btn(mode === 'existing' ? '#4f8cff' : '#555')}>Bestehende Agenten</button>
        </div>
        {mode === 'pack' && (
          <>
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
                <div style={{ fontSize: 11, color: '#777', marginTop: 4 }}>
                  Hinweis: Tools und Permissions kommen aus dem Host bzw. Agent-Store, nicht aus dem Pack. Ein Pack liefert nur Slots, Rollen, Personas, Skills/Routinen und Asks.
                </div>
                <div style={{ display: 'grid', gap: 8, marginTop: 10 }}>
                  {pack.agents.map((slot) => (
                    <div key={slot.slot} style={{ padding: 8, border: '1px solid #333', borderRadius: 4, background: '#161616' }}>
                      <div style={{ fontSize: 12, marginBottom: 4 }}>
                        <strong>{slot.name}</strong>{slot.lead ? ' (Lead)' : ''}
                        <span style={{ color: '#777' }}> · Slot „{slot.slot}“</span>
                      </div>
                      <label style={{ fontSize: 11, color: '#999', display: 'block' }}>
                        Prompt
                        <textarea
                          aria-label={'Prompt ' + slot.slot}
                          rows={3}
                          value={slotEdits[slot.slot]?.prompt ?? ''}
                          onChange={(e) => setSlotEdits((prev) => ({ ...prev, [slot.slot]: { prompt: e.target.value, tools: prev[slot.slot]?.tools ?? DEFAULT_SLOT_TOOLS.join(', ') } }))}
                          style={{ ...inp, width: '100%', boxSizing: 'border-box', marginTop: 2, fontFamily: 'monospace', fontSize: 12 }}
                        />
                      </label>
                      <label style={{ fontSize: 11, color: '#999', display: 'block', marginTop: 4 }}>
                        Tools (Komma-getrennt, Host begrenzt sie)
                        <input
                          aria-label={'Tools ' + slot.slot}
                          value={slotEdits[slot.slot]?.tools ?? ''}
                          onChange={(e) => setSlotEdits((prev) => ({ ...prev, [slot.slot]: { prompt: prev[slot.slot]?.prompt ?? '', tools: e.target.value } }))}
                          style={{ ...inp, width: '100%', boxSizing: 'border-box', marginTop: 2, fontSize: 12 }}
                        />
                      </label>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </>
        )}
        {mode === 'existing' && (
          <>
            {optionsError ? <div style={{ color: '#f85149', fontSize: 12, marginBottom: 8 }}>Kandidaten nicht lesbar: {optionsError}</div> : null}
            {options === null ? <p style={{ color: '#999', fontSize: 12 }}>Lade Kandidaten…</p>
              : options.length === 0 ? <p style={{ color: '#999', fontSize: 12 }}>Keine für dieses Projekt nutzbaren Agenten.</p>
                : options.map((option) => {
                  const chosen = Boolean(selection[option.id])
                  return (
                    <div key={option.id} style={{ padding: 8, border: '1px solid #333', borderRadius: 4, marginBottom: 6, fontSize: 12, display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
                      <label style={{ display: 'flex', gap: 6, alignItems: 'center', cursor: 'pointer' }}>
                        <input type="checkbox" checked={chosen} onChange={(e) => toggleMember(option, e.target.checked)} aria-label={option.name} />
                        <strong>{option.name}</strong>
                      </label>
                      <input value={selection[option.id]?.role ?? ''} disabled={!chosen} onChange={(e) => setMemberRole(option.id, e.target.value)} placeholder="Team-Rolle" style={{ ...inp, width: 160 }} aria-label={`Rolle für ${option.name}`} />
                      <label style={{ display: 'flex', gap: 4, alignItems: 'center', color: chosen ? '#d4d4d4' : '#555', cursor: chosen ? 'pointer' : 'not-allowed' }}>
                        <input type="checkbox" checked={Boolean(selection[option.id]?.lead)} disabled={!chosen} onChange={(e) => setMemberLead(option.id, e.target.checked)} aria-label={`Lead: ${option.name}`} /> Lead
                      </label>
                      <span style={{ fontSize: 10, color: '#777' }}>
                        {option.tools.length > 0 ? option.tools.join(', ') : 'keine Tools'}
                      </span>
                      <span
                        style={{ fontSize: 10, color: option.persistent ? '#5cb85c' : '#f0ad4e' }}
                        title={option.persistent ? 'Im Agent-Store, über den Agent-Editor bearbeitbar' : 'Nur im laufenden Prozess, nicht im Agent-Store'}
                      >
                        {option.persistent ? 'global' : 'session-lokal'}
                      </span>
                    </div>
                  )
                })}
          </>
        )}
        <div style={{ display: 'grid', gap: 8, marginBottom: 12 }}>
          <label style={{ fontSize: 12, color: '#999' }}>Name<input value={name} onChange={(e) => setName(e.target.value)} style={{ ...inp, display: 'block', marginTop: 2 }} /></label>
          <label style={{ fontSize: 12, color: '#999' }}>Beschreibung (optional)<input value={description} onChange={(e) => setDescription(e.target.value)} style={{ ...inp, display: 'block', marginTop: 2 }} /></label>
          {mode === 'pack' && pack?.asks.map((ask) => (
            <label key={ask.id} style={{ fontSize: 12, color: '#999' }}>
              {ask.label || ask.id}{ask.example ? <span style={{ color: '#666' }}> (z. B. {ask.example})</span> : null}
              <input value={answers[ask.id] || ''} onChange={(e) => setAnswers((prev) => ({ ...prev, [ask.id]: e.target.value }))} style={{ ...inp, display: 'block', marginTop: 2 }} />
            </label>
          ))}
          {mode === 'pack' && isExpert && pack && pack.agents.map((slot) => (
            <label key={slot.slot} style={{ fontSize: 12, color: '#999' }}>
              Name für Slot „{slot.slot}“ (Standard: {slot.name})
              <input value={names[slot.slot] || ''} onChange={(e) => setNames((prev) => ({ ...prev, [slot.slot]: e.target.value }))} placeholder={slot.name} style={{ ...inp, display: 'block', marginTop: 2 }} />
            </label>
          ))}
        </div>
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          <button onClick={() => void runPreview()} disabled={busy !== null || !canPreview} style={btn('#f0ad4e', busy !== null || !canPreview)}>
            {busy === 'preview' ? 'Prüft…' : 'Vorschau'}
          </button>
          <button onClick={() => void apply()} disabled={!canApply || busy !== null} style={btn('#27ae60', !canApply || busy !== null)} title={canApply ? '' : 'Zuerst eine fehlerfreie Vorschau'}>
            {busy === 'apply' ? 'Legt an…' : 'Anlegen'}
          </button>
          {mode === 'pack' && pack && !answersCoverAsks(pack, answers) ? <span style={{ fontSize: 11, color: '#f0ad4e', alignSelf: 'center' }}>Offene Fragen beantworten.</span> : null}
          {mode === 'existing' && !membersReady ? <span style={{ fontSize: 11, color: '#f0ad4e', alignSelf: 'center' }}>Mindestens einen Agenten wählen, Rolle angeben und genau einen Lead setzen.</span> : null}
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
            <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
              <button onClick={openDeleteTeam} style={btn('#c0392b')}>Team löschen</button>
              <button onClick={() => setDetail(null)} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer', fontSize: 16 }}>×</button>
            </div>
          </div>
          {detail.description ? <p style={{ color: '#999', fontSize: 12, marginTop: 0 }}>{detail.description}</p> : null}
          <div style={{ fontSize: 12, display: 'grid', gap: 4, marginBottom: 10 }}>
            {(detail.members || []).map((member, index) => {
              const option = detailOptions.find((candidate) => candidate.id === member.agentId)
              return (
                <div key={`${member.agentId}-${index}`} style={{ display: 'flex', gap: 6, alignItems: 'center', flexWrap: 'wrap' }}>
                  <span style={{ color: member.lead ? '#f0ad4e' : '#d4d4d4' }}>{member.role || 'Mitglied'}</span>
                  {member.lead ? <span style={{ color: '#f0ad4e' }}> · Lead</span> : null}
                  {option ? <span style={{ color: '#999' }}> · {option.name}</span> : null}
                  {option && option.tools.length > 0 ? <span style={{ color: '#666' }}> · Tools: {option.tools.join(', ')}</span> : null}
                  {isExpert && member.agentId ? <span style={{ color: '#666', fontFamily: 'monospace' }}> · {member.agentId}</span> : null}
                  {option ? <span style={{ fontSize: 10, color: option.persistent ? '#5cb85c' : '#f0ad4e' }}>{option.persistent ? 'global' : 'session-lokal'}</span> : null}
                  {member.agentId ? (
                    <button
                      onClick={() => setMemberEdit({
                        agentId: member.agentId!,
                        name: option?.name || member.role || 'Agent',
                        prompt: option?.prompt || '',
                        tools: (option?.tools?.length ? option.tools : DEFAULT_SLOT_TOOLS).join(', '),
                      })}
                      title="Prompt und Tools dieses Team-Agenten bearbeiten"
                      style={{ ...btn('#555'), fontSize: 11, padding: '2px 8px' }}
                    >
                      Prompt & Tools
                    </button>
                  ) : null}
                  {option?.persistent ? (
                    <button
                      onClick={() => navigate('/agents?agent=' + encodeURIComponent(option.name))}
                      title="Agent-Store: Modell, Rollen und Berechtigungen im Agent-Editor bearbeiten"
                      style={{ ...btn('#444'), fontSize: 11, padding: '2px 8px' }}
                    >
                      Agent-Editor
                    </button>
                  ) : null}
                </div>
              )
            })}
          </div>
          {memberEdit ? (
            <div style={{ border: '1px solid #444', borderRadius: 4, padding: 10, marginBottom: 10, background: '#161616' }}>
              <div style={{ fontSize: 12, marginBottom: 6 }}>
                Bearbeite <strong>{memberEdit.name}</strong>
                <span style={{ color: '#666', fontFamily: 'monospace', fontSize: 10 }}> · {memberEdit.agentId}</span>
              </div>
              <label style={{ fontSize: 11, color: '#999', display: 'block' }}>
                Prompt
                <textarea
                  aria-label="Prompt"
                  rows={5}
                  value={memberEdit.prompt}
                  onChange={(e) => setMemberEdit((prev) => prev ? { ...prev, prompt: e.target.value } : prev)}
                  style={{ ...inp, width: '100%', boxSizing: 'border-box', marginTop: 2, fontFamily: 'monospace', fontSize: 12 }}
                />
              </label>
              <label style={{ fontSize: 11, color: '#999', display: 'block', marginTop: 6 }}>
                Tools (Komma-getrennt, Host begrenzt sie)
                <input
                  aria-label="Tools"
                  value={memberEdit.tools}
                  onChange={(e) => setMemberEdit((prev) => prev ? { ...prev, tools: e.target.value } : prev)}
                  style={{ ...inp, width: '100%', boxSizing: 'border-box', marginTop: 2, fontSize: 12 }}
                />
              </label>
              <div style={{ display: 'flex', gap: 6, marginTop: 8 }}>
                <button onClick={() => void saveMember()} disabled={busy === 'member'} style={btn('#27ae60', busy === 'member')}>
                  {busy === 'member' ? 'Speichert…' : 'Speichern'}
                </button>
                <button onClick={() => setMemberEdit(null)} style={btn('#555')}>Abbrechen</button>
              </div>
            </div>
          ) : null}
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

      <DeleteTeamDialog
        team={deleteTarget}
        busy={busy === 'delete'}
        onConfirm={(deleteAgents) => { void deleteTeam(deleteAgents) }}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  )
}
