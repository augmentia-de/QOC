import { describe, expect, it } from 'vitest'
import { answersCoverAsks, buildTeamSpec, membersAreComplete, nextApplyKey, previewVerdict, teamLabel } from './teamsForm'

const form = {
  projectId: ' prj_x ',
  name: ' My Team ',
  description: '  ',
  packId: ' coding-team ',
  answers: { repo: ' owner/name ', note: '  ' },
  names: { lead: ' Tech Lead ' },
  members: [],
  workspaceHint: ' ',
  slotEdits: {},
}

describe('buildTeamSpec', () => {
  it('trims values and drops empty ones', () => {
    const spec = buildTeamSpec(form) as Record<string, Record<string, string>>
    expect(spec.projectId).toBe('prj_x')
    expect(spec.name).toBe('My Team')
    expect(spec.description).toBe('')
    expect(spec.packId).toBe('coding-team')
    expect(spec.answers).toEqual({ repo: 'owner/name' })
    expect(spec.names).toEqual({ lead: 'Tech Lead' })
    expect(spec.workspaceHint).toBeUndefined()
    expect(spec.persistAgents).toBeUndefined()
    expect(spec.overrides).toBeUndefined()
  })

  it('sends slot overrides with trimmed prompt and parsed tools', () => {
    const spec = buildTeamSpec({
      ...form,
      slotEdits: {
        lead: { prompt: '  Lead prompt  ', tools: 'read, write, read' },
        dev: { prompt: '  ', tools: '' },
      },
    }) as Record<string, Record<string, { prompt?: string; tools?: string[] }>>
    expect(spec.overrides).toEqual({
      lead: { prompt: 'Lead prompt', tools: ['read', 'write'] },
    })
  })

  it('sends members only without a pack and filters incomplete rows', () => {
    const spec = buildTeamSpec({
      ...form,
      packId: '',
      members: [
        { agentId: ' agt_1 ', role: ' dev ', lead: true },
        { agentId: '', role: 'x' },
        { agentId: 'agt_2', role: '' },
      ],
    }) as Record<string, unknown>
    expect(spec.packId).toBeUndefined()
    expect(spec.members).toEqual([{ agentId: 'agt_1', role: 'dev', lead: true }])
  })

  it('keeps the pack path free of members', () => {
    const spec = buildTeamSpec({
      ...form,
      members: [{ agentId: 'agt_1', role: 'dev' }],
    }) as Record<string, unknown>
    expect(spec.members).toBeUndefined()
  })
})

describe('answersCoverAsks', () => {
  it('requires an answer for every ask', () => {
    const pack = { id: 'p', label: 'P', agents: [], asks: [{ id: 'repo', label: 'Repo?', example: '' }] }
    expect(answersCoverAsks(pack, { repo: 'owner/name' })).toBe(true)
    expect(answersCoverAsks(pack, { repo: ' ' })).toBe(false)
    expect(answersCoverAsks(pack, {})).toBe(false)
  })

  it('passes packs without asks', () => {
    expect(answersCoverAsks(null, {})).toBe(true)
    expect(answersCoverAsks({ id: 'p', label: 'P', agents: [], asks: [] }, {})).toBe(true)
  })
})

describe('previewVerdict', () => {
  it('separates blockers, warnings and the approval note', () => {
    const verdict = previewVerdict({
      errors: ['unknown agent: agt_x', '  '],
      warnings: ['model auto'],
      requiresApproval: true,
      approvalReason: 'global agent persistence needs an owner approval',
      agents: [{ role: 'lead' }, { role: 'dev' }],
    })
    expect(verdict.blockers).toEqual(['unknown agent: agt_x'])
    expect(verdict.warnings).toEqual(['model auto'])
    expect(verdict.approval).toContain('approval')
    expect(verdict.agentCount).toBe(2)
  })

  it('treats a missing preview as neutral', () => {
    expect(previewVerdict(null)).toEqual({ blockers: [], warnings: [], approval: null, agentCount: 0 })
  })
})

describe('membersAreComplete', () => {
  it('requires at least one complete row and exactly one lead', () => {
    expect(membersAreComplete([{ agentId: 'agt_1', role: 'dev', lead: true }])).toBe(true)
    expect(membersAreComplete([
      { agentId: 'agt_1', role: 'dev', lead: true },
      { agentId: 'agt_2', role: 'review', lead: false },
    ])).toBe(true)
  })

  it('rejects empty selections, incomplete rows and missing or double leads', () => {
    expect(membersAreComplete([])).toBe(false)
    expect(membersAreComplete([{ agentId: '', role: 'dev', lead: true }])).toBe(false)
    expect(membersAreComplete([{ agentId: 'agt_1', role: 'dev', lead: false }])).toBe(false)
    expect(membersAreComplete([
      { agentId: 'agt_1', role: 'dev', lead: true },
      { agentId: 'agt_2', role: 'review', lead: true },
    ])).toBe(false)
  })
})

describe('teamLabel', () => {
  it('prefers the name and falls back to the id', () => {
    expect(teamLabel({ name: 'Coding Team', id: 't1' })).toBe('Coding Team')
    expect(teamLabel({ name: '  ', id: 't1' })).toBe('t1')
  })
})

describe('nextApplyKey', () => {
  it('reuses the key for an unchanged spec and rotates it on edits', () => {
    let made = 0
    const makeKey = () => `key-${++made}`
    const first = nextApplyKey(null, '{"name":"A"}', makeKey)
    expect(first.key).toBe('key-1')
    expect(nextApplyKey(first, '{"name":"A"}', makeKey)).toBe(first)
    expect(nextApplyKey(first, '{"name":"B"}', makeKey).key).toBe('key-2')
  })
})
