import { useEffect, useState } from 'react'

export interface DeleteTeamAgent {
  id: string
  name?: string
  role?: string
  lead?: boolean
}

export interface DeleteTeamTarget {
  id: string
  name: string
  agents: DeleteTeamAgent[]
}

interface DeleteTeamDialogProps {
  team: DeleteTeamTarget | null
  busy?: boolean
  onConfirm: (deleteAgents: boolean) => void
  onCancel: () => void
}

/**
 * Confirmation for deleting a team. Lists the bound agents and asks whether
 * they should be removed with the team; the default keeps them.
 */
export function DeleteTeamDialog({ team, busy = false, onConfirm, onCancel }: DeleteTeamDialogProps) {
  const [deleteAgents, setDeleteAgents] = useState(false)

  useEffect(() => {
    setDeleteAgents(false)
  }, [team?.id])

  if (!team) return null

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Team löschen"
      data-testid="delete-team-dialog"
      style={{
        position: 'fixed', inset: 0, background: 'rgba(0,0,0,0.6)', display: 'flex',
        alignItems: 'center', justifyContent: 'center', zIndex: 2000,
      }}
    >
      <div style={{ background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', borderRadius: 8, padding: 16, minWidth: 320, maxWidth: '80vw' }}>
        <h2 style={{ fontSize: 14, color: '#f0ad4e', margin: '0 0 8px' }}>Team löschen</h2>
        <p style={{ margin: '0 0 10px', fontSize: 13 }}>
          „{team.name}“ wird entfernt. Team-Sessions und Team-Bindungen werden gelöscht;
          die Chat-Sessions selbst bleiben erhalten.
        </p>
        <div style={{ fontSize: 12, color: '#999', marginBottom: 4 }}>
          Agenten des Teams ({team.agents.length})
        </div>
        {team.agents.length === 0 ? (
          <p style={{ fontSize: 12, color: '#777', margin: '0 0 10px' }}>Keine Agenten gebunden.</p>
        ) : (
          <ul style={{ margin: '0 0 10px', paddingLeft: 18, fontSize: 12, display: 'grid', gap: 2 }}>
            {team.agents.map((agent) => (
              <li key={agent.id}>
                <span style={{ color: agent.lead ? '#f0ad4e' : '#d4d4d4' }}>{agent.role || 'Mitglied'}</span>
                {agent.lead ? <span style={{ color: '#f0ad4e' }}> · Lead</span> : null}
                <span style={{ color: '#999' }}> · {agent.name || agent.id}</span>
              </li>
            ))}
          </ul>
        )}
        <label style={{ display: 'flex', gap: 6, alignItems: 'center', fontSize: 12, marginBottom: 12 }}>
          <input
            type="checkbox"
            checked={deleteAgents}
            disabled={team.agents.length === 0 || busy}
            onChange={(event) => setDeleteAgents(event.target.checked)}
          />
          Agenten ebenfalls löschen
        </label>
        <div style={{ display: 'flex', gap: 8, justifyContent: 'flex-end' }}>
          <button
            type="button"
            onClick={onCancel}
            disabled={busy}
            style={{ background: '#555', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, cursor: busy ? 'not-allowed' : 'pointer', fontSize: 12 }}
          >
            Abbrechen
          </button>
          <button
            type="button"
            onClick={() => onConfirm(deleteAgents)}
            disabled={busy}
            data-testid="delete-team-confirm"
            style={{ background: '#d9534f', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, cursor: busy ? 'not-allowed' : 'pointer', fontSize: 12 }}
          >
            {busy ? 'Löscht…' : 'Löschen'}
          </button>
        </div>
      </div>
    </div>
  )
}

export default DeleteTeamDialog
