/**
 * Pure form logic for the team wizard. No React, no fetch: this module is
 * the testable core between the pack view and the team HTTP API.
 */

export interface PackSlot {
  slot: string
  lead: boolean
  name: string
  role: string
  model: string
  persona?: string
}

/** Tools a team agent gets unless the operator changes them. */
export const DEFAULT_SLOT_TOOLS = ['read', 'write', 'edit']

/** One editable pack slot: prompt text and a comma-separated tool list. */
export interface SlotEdit {
  prompt: string
  tools: string
}

/** Parses "read, write,edit" into a de-duplicated tool list. */
export function parseTools(value: string): string[] {
  const seen = new Set<string>()
  for (const part of value.split(',')) {
    const tool = part.trim()
    if (tool) seen.add(tool)
  }
  return [...seen]
}

export interface PackAsk {
  id: string
  label: string
  example: string
}

export interface PackView {
  id: string
  version?: string
  label: string
  description?: string
  instructions?: string
  workspaceHint?: string
  agents: PackSlot[]
  asks: PackAsk[]
  firstPrompts?: string[]
  skillCount?: number
  routineCount?: number
}

export interface TeamMemberInput {
  agentId: string
  role: string
  lead?: boolean
}

export interface TeamSpecForm {
  projectId: string
  name: string
  description: string
  packId: string
  answers: Record<string, string>
  names: Record<string, string>
  members: TeamMemberInput[]
  workspaceHint: string
  slotEdits: Record<string, SlotEdit>
}

export interface TeamPreviewResult {
  agents?: Array<{ role?: string; name?: string; model?: string }>
  skills?: Array<{ name?: string }>
  routines?: Array<{ name?: string }>
  warnings?: string[]
  errors?: string[]
  requiresApproval?: boolean
  approvalReason?: string
}

/** One catalogue agent offered by GET /api/teams/agents (tools are host-owned). */
export interface AgentOption {
  id: string
  name: string
  role: string
  tools: string[]
  persistent: boolean
  prompt?: string
}

/**
 * Wizard invariant for member mode: every selected row is complete and
 * exactly one row is the lead. The backend preview re-checks mayUse and
 * the lead itself; this keeps the button honest before the request.
 */
export function membersAreComplete(members: TeamMemberInput[]): boolean {
  const complete = members.filter((member) => trimmed(member.agentId) !== '' && trimmed(member.role) !== '')
  return complete.length > 0 && complete.filter((member) => member.lead).length === 1
}

function trimmed(value: string | undefined): string {
  return typeof value === 'string' ? value.trim() : ''
}

function cleanMap(values: Record<string, string>): Record<string, string> {
  const out: Record<string, string> = {}
  for (const [key, value] of Object.entries(values)) {
    const clean = trimmed(value)
    if (clean) out[key] = clean
  }
  return out
}

/**
 * The spec sent to `POST /api/teams/preview` and `POST /api/teams`.
 * Team agents are always persisted by the backend, so no persistence flag is
 * sent. Per-slot prompt and tool wishes travel as `overrides`; the backend
 * clamps the tools against the caller's capabilities.
 */
export function buildTeamSpec(form: TeamSpecForm): Record<string, unknown> {
  const packId = trimmed(form.packId)
  const members = packId
    ? []
    : form.members
        .map((member) => ({
          agentId: trimmed(member.agentId),
          role: trimmed(member.role),
          lead: member.lead === true,
        }))
        .filter((member) => member.agentId && member.role)
  const spec: Record<string, unknown> = {
    projectId: trimmed(form.projectId),
    name: trimmed(form.name),
    description: trimmed(form.description),
    answers: cleanMap(form.answers),
    names: cleanMap(form.names),
  }
  const overrides: Record<string, { prompt?: string; tools?: string[] }> = {}
  for (const [slot, edit] of Object.entries(form.slotEdits || {})) {
    const prompt = trimmed(edit?.prompt)
    const tools = parseTools(edit?.tools || '')
    if (!prompt && tools.length === 0) continue
    overrides[slot] = { ...(prompt ? { prompt } : {}), ...(tools.length ? { tools } : {}) }
  }
  if (Object.keys(overrides).length > 0) spec.overrides = overrides
  if (packId) spec.packId = packId
  if (members.length > 0) spec.members = members
  const workspaceHint = trimmed(form.workspaceHint)
  if (workspaceHint) spec.workspaceHint = workspaceHint
  return spec
}

/** True when every ask of the pack has a non-empty answer. */
export function answersCoverAsks(pack: PackView | null, answers: Record<string, string>): boolean {
  if (!pack || pack.asks.length === 0) return true
  return pack.asks.every((ask) => trimmed(answers[ask.id]) !== '')
}

/**
 * Preview verdict for the wizard: blockers must be fixed, warnings are
 * information, the approval note explains why apply would be rejected.
 */
export function previewVerdict(preview: TeamPreviewResult | null): {
  blockers: string[]
  warnings: string[]
  approval: string | null
  agentCount: number
} {
  if (!preview) return { blockers: [], warnings: [], approval: null, agentCount: 0 }
  return {
    blockers: (preview.errors || []).filter((error) => trimmed(error) !== ''),
    warnings: (preview.warnings || []).filter((warning) => trimmed(warning) !== ''),
    approval: preview.requiresApproval ? preview.approvalReason || 'Apply würde ohne Approval abgelehnt.' : null,
    agentCount: Array.isArray(preview.agents) ? preview.agents.length : 0,
  }
}

/** Display label for one team used in lists and selects. */
export function teamLabel(team: { name?: string; id: string }): string {
  return trimmed(team.name) || team.id
}

/** Idempotency key bound to the exact spec it was created for. */
export interface ApplyKey {
  spec: string
  key: string
}

/**
 * Reuse the key while the spec is unchanged (double click, retry after a
 * network error); rotate it as soon as the user edits the spec.
 */
export function nextApplyKey(previous: ApplyKey | null, specText: string, makeKey: () => string): ApplyKey {
  return previous && previous.spec === specText ? previous : { spec: specText, key: makeKey() }
}
