import { useEffect, useRef, useState } from 'react';
import './ChatPage.css';
import { Catalog, QocApi, Questions, Sessions, Teams, Files } from '../../services/qocApi';
import { openSse } from '@shared/sse'
import type { SseConnection } from '@shared/sse'
import { renderMarkdown } from '@shared/markdown'
import { useIsMobile } from '../../hooks/useMediaQuery'
import { usePanelLayout, type PanelId } from './usePanelLayout'
import { useUiMode } from '../../uiMode'
import { Splitter } from './Splitter'
import { CollapsiblePanel } from './CollapsiblePanel'
import { FileTreePanel } from './FileTreePanel'
import { FileViewerPanel } from './FileViewerPanel'
import { LlmTracePanel } from './LlmTracePanel'

interface SessionInfo { id: string; title?: string; agent?: string; directory?: string; created?: string; teamId?: string; teamName?: string }
interface TeamInfo { id: string; name: string; description?: string; memberCount?: number }
interface ChatMessage { id: string; role: 'user' | 'assistant' | 'tool' | 'error'; text: string; time?: string }
interface AgentOption { value: string; label: string; category?: string }
interface TaskInfo { id: string; agent?: string; state?: string; text?: string; error?: string; childSession?: string; tokens?: number }
interface ProcessInfo { id: string; command?: string; state?: string; exit?: number | null; stdout?: string; stderr?: string }
interface PermissionInfo { id: string; sessionId: string; action: string; resources: string[]; message?: string }
interface QuestionOption { label: string; description?: string }
interface QuestionEntry { question: string; options?: QuestionOption[]; multiple?: boolean }
interface QuestionInfo { id: string; sessionId: string; questions?: QuestionEntry[] }

// crypto.randomUUID() is only available in secure contexts (HTTPS or localhost).
// When the UI is served over plain HTTP on a LAN address (e.g. from a phone),
// fall back to a getRandomValues-based RFC 4122 v4 UUID so message handling
// keeps working in insecure contexts.
function uid(): string {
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
function roleClass(role: ChatMessage['role']): string {
  if (role === 'user') return '#337ab7'
  if (role === 'assistant') return '#5bc0de'
  if (role === 'error') return '#d9534f'
  return '#999'
}

export default function ChatPage() {
  const isMobile = useIsMobile();
  const layout = usePanelLayout();
  const { isExpert } = useUiMode();
  // Optional team module: /config.js tells the UI whether teams exist at all,
  // so the options are hidden by design instead of by a swallowed error.
  const teamsEnabled = typeof window !== 'undefined' && (window as any).QOC_AUTH?.teamsEnabled === true;
  type TeamMode = 'auto' | 'direct' | 'discuss' | 'delegate';
  const [teamMode, setTeamMode] = useState<TeamMode>('auto');

  const [sessions, setSessions] = useState<SessionInfo[]>([])
  const [teams, setTeams] = useState<TeamInfo[]>([])
  const [currentTeam, setCurrentTeam] = useState<TeamInfo | null>(null)
  const [sessionId, setSessionId] = useState<string | null>(null)
  const [messages, setMessages] = useState<ChatMessage[]>([])
  const [messageWindow, setMessageWindow] = useState(100)
  const [input, setInput] = useState('')
  const [sending, setSending] = useState(false)
  const [status, setStatus] = useState('ready')
  const [agents, setAgents] = useState<AgentOption[]>([])
  const [agent, setAgent] = useState('')
  // Expert mode shows tool calls by default; an explicit toggle still wins.
  const [showDetails, setShowDetails] = useState(() => {
    const stored = localStorage.getItem('qoc.showDetails')
    return stored === null ? isExpert : stored === 'true'
  })
  const [showLlm, setShowLlm] = useState(() => localStorage.getItem('qoc.showLlm') === 'true')
  const [events, setEvents] = useState<string[]>([])
  const [tasks, setTasks] = useState<TaskInfo[]>([])
  const [processes, setProcesses] = useState<ProcessInfo[]>([])
  const [questions, setQuestions] = useState<QuestionInfo[]>([])
  const [pendingPermission, setPendingPermission] = useState<PermissionInfo | null>(null)
  const [questionText, setQuestionText] = useState<Record<string, string>>({})
  const [questionSelected, setQuestionSelected] = useState<Record<string, string[]>>({})

  // new parity state
  const [currentDir, setCurrentDir] = useState<string>('.')
  const [currentFile, setCurrentFile] = useState<string | null>(null)
  const [mobileOpen, setMobileOpen] = useState(false)
  const [inputExpanded, setInputExpanded] = useState(false)
  const [lastTaskExpanded, setLastTaskExpanded] = useState(false)
  const [lastTask, setLastTask] = useState('')
  const [lastTaskH, setLastTaskH] = useState(70)
  const [inputH, setInputH] = useState(90)
  const sseRef = useRef<SseConnection | null>(null)
  const sessionIdRef = useRef<string | null>(null)
  // Reconciliation after a reconnect: events emitted while the chat page was
  // unmounted (e.g. during a HITL approval) are not replayed, so the persisted
  // messages are reloaded when the live stream stays quiet after connecting.
  const lastEventAtRef = useRef(0)
  const reconcileTimerRef = useRef<number | null>(null)
  const repliedPermissionIdsRef = useRef<Set<string>>(new Set())
  // Agent of the currently selected session, applied when the agent options
  // finish loading (switchSession may run before loadSelectors resolves).
  const sessionAgentRef = useRef('')
  const currentAssistantIdRef = useRef<string | null>(null)
  const assistantRawRef = useRef('')
  const sawStreamedRef = useRef(false)
  const sendingRef = useRef(false)
  const permissionTimerRef = useRef<number | null>(null)
  const taskTimerRef = useRef<number | null>(null)
  const questionTimerRef = useRef<number | null>(null)
  const sideRef = useRef<HTMLElement | null>(null)

  const pushEvent = (text: string) => setEvents((prev) => [text, ...prev].slice(0, 50))
  const addMessage = (role: ChatMessage['role'], text: string, time?: string): string => {
    const id = uid(); setMessages((prev) => [...prev, { id, role, text, time }]); return id
  }
  const updateMessage = (id: string, text: string) => setMessages((prev) => prev.map((m) => (m.id === id ? { ...m, text } : m)))
  const visibleMessages = messages.length <= messageWindow ? messages : messages.slice(messages.length - messageWindow)

  // Auto-scroll: follow the stream while the user stays at the bottom; when
  // they scroll up to read, new messages no longer yank the view around.
  const messagesRef = useRef<HTMLDivElement | null>(null)
  const stickToBottomRef = useRef(true)
  const onMessagesScroll = () => {
    const el = messagesRef.current
    if (!el) return
    stickToBottomRef.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80
  }
  useEffect(() => {
    const el = messagesRef.current
    if (!el || !stickToBottomRef.current) return
    el.scrollTop = el.scrollHeight
  }, [messages])

  const closeSse = () => { sseRef.current?.close(); sseRef.current = null }
  const loadTasks = async (id: string): Promise<boolean> => {
    try {
      const data = await Sessions.tasks(id); const list = Array.isArray(data?.data) ? data.data as TaskInfo[] : []
      setTasks(list); return list.some((t) => t.state === 'running')
    } catch (e) { pushEvent('tasks: ' + (e instanceof Error ? e.message : String(e))); return false }
  }
  const loadProcesses = async (id: string) => {
    try { const data = await Sessions.processes(id); const list = Array.isArray(data?.data) ? data.data as ProcessInfo[] : []; setProcesses(list); return list.some((p) => p.state === 'running') }
    catch (e) { pushEvent('processes: ' + (e instanceof Error ? e.message : String(e))); return false }
  }
  const startTaskPoll = (id: string) => {
    if (taskTimerRef.current !== null) { window.clearInterval(taskTimerRef.current); taskTimerRef.current = null }
    void loadTasks(id).then((running) => {
      if (!running) return
      taskTimerRef.current = window.setInterval(() => {
        if (sessionIdRef.current !== id) { if (taskTimerRef.current !== null) { window.clearInterval(taskTimerRef.current); taskTimerRef.current = null } return }
        void loadTasks(id).then((still) => { if (!still && taskTimerRef.current !== null) { window.clearInterval(taskTimerRef.current); taskTimerRef.current = null } })
      }, 5000)
    })
  }
  const loadQuestions = async () => {
    try { const data = await Questions.list(); setQuestions(Array.isArray(data?.data) ? data.data as QuestionInfo[] : []) }
    catch { /* keep */ }
  }

  const handleSseEvent = (event: unknown) => {
    const ev = event as Record<string, unknown>
    lastEventAtRef.current = Date.now()
    if (ev && typeof ev._type === 'string') {
      switch (ev._type) {
        // A finished step is fully persisted: replace the streamed view with
        // the authoritative history so missed deltas cannot leave it partial.
        case 'StepEnded': { if (sessionIdRef.current) void loadMessages(sessionIdRef.current); break }
        case 'TextStarted': { sawStreamedRef.current = true; const id = addMessage('assistant', '', typeof ev.time === 'string' ? ev.time : undefined); currentAssistantIdRef.current = id; assistantRawRef.current = ''; break }
        case 'TextDelta': { sawStreamedRef.current = true; if (!currentAssistantIdRef.current) { const id = addMessage('assistant', '', typeof ev.time === 'string' ? ev.time : undefined); currentAssistantIdRef.current = id } assistantRawRef.current += typeof ev.text === 'string' ? ev.text : ''; const id = currentAssistantIdRef.current; if (id) updateMessage(id, assistantRawRef.current); break }
        case 'TextEnded': { if (typeof ev.text === 'string' && !assistantRawRef.current) assistantRawRef.current = ev.text; const id = currentAssistantIdRef.current; if (id) updateMessage(id, assistantRawRef.current || (typeof ev.text === 'string' ? ev.text : '')); currentAssistantIdRef.current = null; assistantRawRef.current = ''; break }
        case 'ToolCallRequested': { if (!showDetails) break; sawStreamedRef.current = true; const name = typeof ev.name === 'object' && ev.name !== null && 'value' in ev.name ? String((ev.name as { value?: unknown }).value) : String(ev.name ?? ''); let input = ''; try { input = typeof ev.input === 'string' ? ev.input : JSON.stringify(ev.input) } catch { input = String(ev.input) } if (input.length > 1500) input = input.slice(0, 1500) + '…'; addMessage('tool', '🔧 ' + name + '(' + input + ')'); break }
        case 'ToolResultProvided': { if (!showDetails) break; sawStreamedRef.current = true; const outcome = ev.outcome as { text?: unknown; value?: unknown } | undefined; const result = outcome?.text ?? (outcome?.value ? JSON.stringify(outcome.value) : ''); const trimmed = String(result ?? '').slice(0, 4000); addMessage('tool', '↳ ' + (trimmed || '(no result)')); break }
        case 'ToolFailed': addMessage('error', '⚠ ' + String(ev.message ?? 'Tool failed')); break
        case 'ProviderFailed': addMessage('error', 'Provider error: ' + String(ev.message ?? '')); break
        case 'RetryScheduled': addMessage('tool', '⏳ Retry in ' + String(ev.delay ?? '') + 's (Versuch ' + String(ev.attempt ?? '') + ')'); break
        case 'SubagentStarted': case 'SubagentFinished': case 'SubagentCancelled': pushEvent(String(ev._type) + (typeof ev.agent === 'string' ? ': ' + ev.agent : '')); void loadTasks(sessionIdRef.current ?? ''); break
        case 'LlmRequest': case 'LlmResponse': if (showLlm) pushEvent(String(ev._type)); break
        case 'ShellStarted': case 'ShellEnded': pushEvent(String(ev._type) + (typeof ev.id === 'string' ? ': ' + ev.id : '')); void loadProcesses(sessionIdRef.current ?? ''); break
        default: pushEvent(String(ev._type))
      }
      return
    }
    if (typeof ev.type === 'string') {
      if (ev.type === 'tool_result') { const trimmed = String(ev.result ?? '').slice(0, 4000); addMessage('tool', '↳ ' + (trimmed || '(no result)')); return }
      pushEvent(ev.type + (typeof (ev.data as { text?: unknown } | undefined)?.text === 'string' ? ': ' + String((ev.data as { text: string }).text).slice(0, 80) : ''))
    }
  }

  const connectSse = (id: string) => {
    sseRef.current?.close(); sseRef.current = null; if (!id) return
    const connectedAt = Date.now()
    if (reconcileTimerRef.current !== null) { window.clearTimeout(reconcileTimerRef.current); reconcileTimerRef.current = null }
    const connection = openSse(`/api/event?session=${encodeURIComponent(id)}&live=true`, {
      onOpen: () => {
        // If the server turn finished while this page was unmounted, no live
        // event follows the reconnect. Reload the history only when the
        // stream stays quiet, so an active stream is not overwritten.
        reconcileTimerRef.current = window.setTimeout(() => {
          reconcileTimerRef.current = null
          if (sessionIdRef.current !== id || lastEventAtRef.current > connectedAt) return
          void loadMessages(id)
        }, 2000)
      },
      onEvent: handleSseEvent,
      onError: () => { if (sessionIdRef.current !== id) return; setStatus('SSE getrennt – reconnecting...'); window.setTimeout(() => { if (sessionIdRef.current === id) connectSse(id) }, 3000) },
    })
    sseRef.current = connection; setStatus('Session ' + id.slice(0, 12) + '…')
  }

  const loadMessages = async (id: string) => {
    try {
      const data = await Sessions.messages(id, showDetails); const list = Array.isArray(data?.data) ? data.data : []
      const mapped: ChatMessage[] = []
      for (const item of list) {
        const message = item as { type?: string; text?: string; tools?: Array<{ name?: string; input?: unknown; result?: unknown }>; time?: string }
        const type = (message.type || '').toLowerCase()
        const role: ChatMessage['role'] = type.includes('user') ? 'user' : type.includes('assistant') ? 'assistant' : 'tool'
        mapped.push({ id: uid(), role, text: message.text || '', time: message.time })
        if (showDetails && Array.isArray(message.tools)) for (const tool of message.tools) {
          let input = ''; try { input = typeof tool.input === 'string' ? tool.input : JSON.stringify(tool.input) } catch { input = String(tool.input) }
          mapped.push({ id: uid(), role: 'tool', text: '🔧 ' + (tool.name || '') + '(' + input + ')', time: message.time })
          mapped.push({ id: uid(), role: 'tool', text: '↳ ' + (tool.result || '(no result)'), time: message.time })
        }
      }
      setMessages(mapped)
      setMessageWindow(100)
    } catch (e) { pushEvent('messages: ' + (e instanceof Error ? e.message : String(e))) }
  }

  const loadSelectors = async () => {
    try {
      const agentsResponse = await Catalog.agents()
      const workflowsEnabled = typeof window === 'undefined' || (window as any).QOC_AUTH?.workflowsEnabled !== false
      const workflowAgents = workflowsEnabled
        ? await QocApi.agents.list().catch(() => ({ agents: [] }))
        : { agents: [] }
      const byName = new Map<string, AgentOption>()
      const engineAgents = Array.isArray(agentsResponse?.data) ? agentsResponse.data : []
      for (const item of engineAgents) {
        const agent = item as { name?: string; id?: string; hidden?: boolean; category?: string }
        if (agent.hidden) continue
        if (agent.name && agent.id) byName.set(agent.name.toLowerCase(), { value: agent.id, label: agent.name, category: agent.category || '' })
      }
      const workflowList = Array.isArray(workflowAgents?.agents) ? workflowAgents.agents : []
      for (const item of workflowList) {
        const agent = item as { name?: string; id?: string; category?: string }
        if (!agent.name || !agent.id) continue
        const engineAgent = engineAgents.find((entry) => (entry as { name?: string }).name?.toLowerCase() === agent.name?.toLowerCase()) as { id?: string } | undefined
        byName.set(agent.name.toLowerCase(), { value: engineAgent?.id || ('wf:' + agent.id), label: agent.name + ' (wf)', category: agent.category || '' })
      }
      const options = Array.from(byName.values())
      // Preselect in order: the selected session's agent, the process default
      // from /config.js (ENGINE_DEFAULT_AGENT), then the first catalogue entry.
      const configured = (typeof window !== 'undefined' ? (window as any).QOC_AUTH?.defaultAgent : undefined) as string | undefined
      const sessionAgent = sessionAgentRef.current
      // A session may carry an agent the catalogue does not list (workflow-only
      // agents, for example). Keep the real value selectable instead of
      // silently showing the default.
      if (sessionAgent && !options.some((o) => o.value === sessionAgent)) {
        options.push({ value: sessionAgent, label: sessionAgent, category: '' })
      }
      const preferred = sessionAgent && options.some((o) => o.value === sessionAgent) ? sessionAgent
        : configured && options.some((o) => o.value === configured) ? configured
          : options[0]?.value
      setAgents(options); if (options.length > 0 && !agent) setAgent(preferred ?? '')
      const teamList = teamsEnabled
        ? await Teams.list().catch((e: unknown) => {
            // Distinguishable state instead of a silent catch: the operator
            // sees why the team options are missing.
            pushEvent('teams nicht lesbar: ' + (e instanceof Error ? e.message : String(e)))
            return [] as unknown[]
          })
        : []
      const normalized = Array.isArray(teamList) ? teamList : (teamList?.data || [])
      setTeams((normalized as TeamInfo[]).filter((t) => t && t.id && t.name))
    } catch (e) { pushEvent('selectors: ' + (e instanceof Error ? e.message : String(e))) }
  }

  /** Selects a session; returns false when the server does not know it. */
  const switchSession = async (id: string): Promise<boolean> => {
    if (!id || id === sessionId) return true
    closeSse(); sessionIdRef.current = id; setSessionId(id); setMessages([])
    stickToBottomRef.current = true
    currentAssistantIdRef.current = null; assistantRawRef.current = ''; sawStreamedRef.current = false
    localStorage.setItem('qoc.sessionId', id)
    try {
      const session = await Sessions.get(id)
      const sessionAgent = typeof session?.agent === 'string' ? session.agent : ''
      sessionAgentRef.current = sessionAgent
      if (session?.teamId) {
        const known = teams.find((t) => t.id === session.teamId)
        setCurrentTeam({ id: session.teamId, name: session.teamName || known?.name || session.teamId.slice(0, 8) })
      } else {
        setCurrentTeam(null)
      }
      if (sessionAgent) {
        // The options may still be loading here (switchSession can run before
        // loadSelectors). Selecting the real session agent immediately keeps
        // the reload from showing the default agent.
        setAgents((prev) => prev.some((o) => o.value === sessionAgent)
          ? prev
          : [...prev, { value: sessionAgent, label: sessionAgent, category: '' }])
        setAgent(sessionAgent)
      }
    } catch (e) {
      pushEvent('session: ' + (e instanceof Error ? e.message : String(e)))
      return false
    }
    await loadMessages(id); connectSse(id); setStatus('Session ' + id.slice(0, 12) + '…'); await loadTasks(id); void loadProcesses(id)
    return true
  }

  const loadSessions = async () => {
    try {
      const data = await Sessions.list(); const list = Array.isArray(data?.data) ? data.data as SessionInfo[] : []
      setSessions(list)
      if (!sessionIdRef.current) {
        // The stored session stays authoritative: the list may be filtered
        // or paginated and must not silently switch the user elsewhere.
        const stored = localStorage.getItem('qoc.sessionId')
        const next = stored || list[0]?.id
        if (next) {
          const restored = await switchSession(next)
          if (!restored && list[0]?.id && list[0].id !== next) await switchSession(list[0].id)
        }
      }
    } catch (e) { pushEvent('sessions: ' + (e instanceof Error ? e.message : String(e))) }
  }

  const newTeamSession = async (teamId: string) => {
    try {
      const data = await Teams.openSession(teamId)
      const id = typeof data?.sessionId === 'string' ? data.sessionId : ''
      if (!id) return
      await loadSessions(); await switchSession(id)
    } catch (e) { pushEvent('new team session: ' + (e instanceof Error ? e.message : String(e))) }
  }

  const newSession = async () => {
    try {
      const data = await Sessions.create(agent ? { agent } : {})
      const id = typeof data?.id === 'string' ? data.id : ''
      if (!id) return
      const createdAgent = data?.data?.agent
      if (typeof createdAgent === 'string' && agents.some((o) => o.value === createdAgent)) setAgent(createdAgent)
      await loadSessions(); await switchSession(id)
    } catch (e) { pushEvent('new session: ' + (e instanceof Error ? e.message : String(e))) }
  }

  const deleteCurrentSession = async () => {
    if (!sessionId) return
    if (!window.confirm('Really delete session?\n\n' + sessionId)) return
    try {
      await Sessions.delete(sessionId)
      closeSse(); sessionIdRef.current = null; setSessionId(null); setMessages([])
      await loadSessions()
      const next = sessions.find((i) => i.id !== sessionId)?.id
      if (next) await switchSession(next)
      else setStatus('Keine Session')
    } catch (e) { pushEvent('delete: ' + (e instanceof Error ? e.message : String(e))) }
  }

  // The pending approval may also be answered on the HITL page. Always
  // reconcile against the server list: drop a stale dialog and pick up one
  // that was opened while this page was unmounted.
  const checkPermissions = async () => {
    const id = sessionIdRef.current
    if (!id) return
    try {
      const data = await Sessions.permissions(id, true)
      const list = (Array.isArray(data?.data) ? data.data as PermissionInfo[] : [])
        .filter((p) => !repliedPermissionIdsRef.current.has(p.id))
      setPendingPermission((prev) => {
        if (prev && !list.some((p) => p.id === prev.id)) return null
        return prev ?? list[0] ?? null
      })
    } catch { /* ignore */ }
  }
  const replyPermission = async (reply: 'ONCE' | 'ALWAYS' | 'REJECT') => {
    if (!pendingPermission) return
    const target = pendingPermission.sessionId || sessionIdRef.current
    if (!target) return
    repliedPermissionIdsRef.current.add(pendingPermission.id)
    try { await Sessions.replyPermission(target, pendingPermission.id, reply) } catch (e) { pushEvent('permission: ' + (e instanceof Error ? e.message : String(e))) }
    setPendingPermission(null)
  }

  const handleCommand = async (command: string) => {
    if (!sessionId) return
    const parts = command.trim().split(/\s+/); const name = parts[0].slice(1)
    addMessage('user', command)
    switch (name) {
      case 'new': await newSession(); break
      case 'interrupt': await Sessions.interrupt(sessionId); pushEvent('Interrupt gesendet'); break
      case 'title': { try { const data = await Sessions.title(sessionId); pushEvent('Titel: ' + (data?.title || '')) } catch (e) { pushEvent('Error: ' + (e instanceof Error ? e.message : String(e))) } break }
      case 'compact': await Sessions.compact(sessionId); pushEvent('Compact done'); await loadMessages(sessionId); break
      case 'revert': await Sessions.revert(sessionId); pushEvent('Revert done'); await loadMessages(sessionId); break
      case 'fork': { try { const tree = await Sessions.tree(sessionId); if (!tree?.leaf) throw new Error('Session has no message to fork'); const data = await Sessions.fork(sessionId, tree.leaf); if (data?.id) { pushEvent('Fork erstellt: ' + String(data.id).slice(0, 12)); await loadSessions(); await switchSession(data.id) } } catch (e) { window.alert('Fork fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e))) } break }
      default: setInput(command); await send()
    }
  }

  const send = async () => {
    // One turn at a time: the button is disabled while sending, and a stale
    // call (keyboard, double click) must not start a second prompt.
    if (sendingRef.current) return
    let text = ''
    try {
      text = input.trim()
      if (!sessionId) { setStatus('Keine Session'); return }
      if (!text) { setStatus('Eingabe leer'); return }
      if (text.startsWith('/')) { await handleCommand(text); setInput(''); return }
      addMessage('user', text)
      setInput('')
      sendingRef.current = true; setSending(true); setStatus('Denke…')
      sawStreamedRef.current = false; currentAssistantIdRef.current = null; assistantRawRef.current = ''
      if (permissionTimerRef.current !== null) window.clearInterval(permissionTimerRef.current)
      permissionTimerRef.current = window.setInterval(() => { void checkPermissions() }, 2000)
      // Team sessions may answer through an explicit collaboration mode;
      // "auto" keeps the ordinary prompt path (server-side routing).
      const data = currentTeam && teamMode !== 'auto' ? await runTeamPrompt(text) : await Sessions.prompt(sessionId, text)
      if (data?.text && !sawStreamedRef.current) addMessage('assistant', data.text)
    } catch (e) {
      const msg = e instanceof Error ? e.message : String(e)
      addMessage('error', 'Error: ' + msg); setStatus('Error: ' + msg)
    } finally {
      if (permissionTimerRef.current !== null) { window.clearInterval(permissionTimerRef.current); permissionTimerRef.current = null }
      sendingRef.current = false; setSending(false); setStatus('ready')
      try { await loadSessions(); if (sessionId) { await loadTasks(sessionId); void loadProcesses(sessionId); startTaskPoll(sessionId) } setLastTask(text) }
      catch (e) { pushEvent('send finalize: ' + (e instanceof Error ? e.message : String(e))) }
    }
  }

  /** Explicit team collaboration: direct, discuss or delegate via the team API. */
  const runTeamPrompt = async (text: string) => {
    if (!currentTeam) throw new Error('keine Team-Session ausgewählt')
    const call = teamMode === 'discuss'
      ? Teams.discuss
      : teamMode === 'delegate'
        ? Teams.delegate
        : (id: string, prompt: string) => Teams.answer(id, prompt)
    const data = await call(currentTeam.id, text)
    const contributors = Array.isArray(data?.contributors) ? data.contributors.map(String) : []
    if (contributors.length > 0) pushEvent('Team-Antwort von: ' + contributors.join(', '))
    return data as { text?: string }
  }

  /** Switching the agent persists server-side; local state alone would lie. */
  const changeAgent = async (next: string) => {
    setAgent(next)
    if (!sessionId || sendingRef.current || next === sessionAgentRef.current) return
    try {
      const data = await Sessions.switchAgent(sessionId, next)
      sessionAgentRef.current = typeof data?.agent === 'string' ? data.agent : next
      setStatus('Agent: ' + (data?.name || next))
    } catch (e) {
      const msg = e instanceof Error ? e.message : String(e)
      setStatus('Agent-Wechsel fehlgeschlagen: ' + msg)
      pushEvent('agent: ' + msg)
    }
  }

  const interrupt = async () => {
    if (!sessionId) { setStatus('Keine Session'); return }
    try { await Sessions.interrupt(sessionId); await loadTasks(sessionId); setStatus('Abgebrochen') } catch (e) { setStatus('Abbrechen fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e))) }
  }

  const replyQuestion = async (q: QuestionInfo) => {
    const selected = questionSelected[q.id] || []; const text = questionText[q.id] || ''
    try { await Questions.reply(q.sessionId, q.id, { selected, text }); await loadQuestions() }
    catch (e) { pushEvent('question: ' + (e instanceof Error ? e.message : String(e))) }
  }

  useEffect(() => { sessionIdRef.current = sessionId }, [sessionId])
  useEffect(() => {
    void (async () => {
      await (async () => { const { handleOidcCallback } = await import('@shared/auth'); await handleOidcCallback() })()
      await loadSelectors(); await loadSessions(); await loadQuestions()
    })()
    questionTimerRef.current = window.setInterval(() => { void loadQuestions(); void checkPermissions() }, 5000)
    return () => {
      closeSse()
      if (reconcileTimerRef.current !== null) window.clearTimeout(reconcileTimerRef.current)
      if (permissionTimerRef.current !== null) window.clearInterval(permissionTimerRef.current)
      if (taskTimerRef.current !== null) window.clearInterval(taskTimerRef.current)
      if (questionTimerRef.current !== null) window.clearInterval(questionTimerRef.current)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // mobile edge swipe
  useEffect(() => {
    if (!isMobile) return
    let startX = 0
    const ts = (e: TouchEvent) => { startX = e.touches[0].clientX }
    const tm = (e: TouchEvent) => {
      const x = e.touches[0].clientX
      if (startX >= window.innerWidth - 24 && startX - x > 40) { setMobileOpen(true); startX = 0 }
    }
    document.addEventListener('touchstart', ts, { passive: true })
    document.addEventListener('touchmove', tm, { passive: true })
    return () => { document.removeEventListener('touchstart', ts); document.removeEventListener('touchmove', tm) }
  }, [isMobile])

  const statusColor = sending ? '#f0ad4e' : '#5cb85c'

  const panelIds: PanelId[] = showLlm
    ? ['files', 'viewer', 'tasks', 'questions', 'events', 'llm']
    : ['files', 'viewer', 'tasks', 'questions', 'events']

  const panelCtx = {
    tasks, questions, events, processes,
    currentDir, setCurrentDir, currentFile, setCurrentFile,
    showLlm, lastTask, setLastTask,
    collapsed: layout.collapsed,
    togglePanel: (id: string) => layout.togglePanel(id as PanelId),
    heights: layout.heights,
    isMobile,
    questionText, setQuestionText, questionSelected, setQuestionSelected,
    replyQuestion,
  }

  return (
    <div className="chat-root">
      <header style={{ display: 'flex', gap: 8, alignItems: 'center', padding: '8px 12px', borderBottom: '1px solid #333', flexWrap: 'wrap' }}>
        <strong style={{ color: '#5bc0de' }}>Chat</strong>
        <select data-testid="chat-session-select" value={sessionId ?? ''} onChange={(e) => void switchSession(e.target.value)} style={selStyle}>
          {sessions.map((s) => {
            const name = (s.title && s.title.trim()) ? s.title
              : (s.teamName ? 'Team: ' + s.teamName : (s.teamId ? 'Team ' + s.teamId.slice(0, 8) : (s.agent || 'Session')));
            const ts = s.created ? new Date(s.created).toLocaleString() : '';
            return (<option key={s.id} value={s.id}>{name + (ts ? ' · ' + ts : '') + ' — ' + s.id.slice(0, 8)}</option>);
          })}
        </select>
        <select data-testid="chat-session-actions" value="" onChange={(e) => {
          const v = e.target.value; e.target.value = '';
          if (v === 'new') void newSession();
          else if (v === 'delete') void deleteCurrentSession();
          else if (v.startsWith('team:')) void newTeamSession(v.slice('team:'.length));
        }} style={selStyle}>
          <option value="" disabled>Session-Aktionen…</option>
          <option value="new">+ Neue Session</option>
          {teams.length > 0 && (
            <optgroup label="Teams">
              {teams.map((t) => (<option key={t.id} value={'team:' + t.id}>+ Team: {t.name}</option>))}
            </optgroup>
          )}
          <option value="delete" disabled={!sessionId}>Session löschen</option>
        </select>
        {currentTeam ? (
          <>
            <span style={{ fontSize: 12, padding: '4px 8px', borderRadius: 4, background: '#2d4a5a', color: '#8fd3f4', border: '1px solid #3d6a80' }}
                  title={'Team-Session · Lead: ' + (agent || '—')} data-testid="chat-team-badge">
              Team: {currentTeam.name}
            </span>
            <select data-testid="chat-team-mode" value={teamMode} onChange={(e) => setTeamMode(e.target.value as typeof teamMode)} style={selStyle} title="Wie das Team antwortet">
              <option value="auto">Team: automatisch</option>
              <option value="direct">Direkt (Lead)</option>
              <option value="discuss">Diskussion</option>
              <option value="delegate">Delegation</option>
            </select>
          </>
        ) : (
          <select data-testid="chat-agent-select" value={agent} onChange={(e) => void changeAgent(e.target.value)} disabled={sending} style={{ ...selStyle, maxWidth: 260 }}>
            {(() => {
              const groups = new Map<string, AgentOption[]>()
              for (const o of agents) { const cat = (o.category || '').trim() || 'Ohne Kategorie'; if (!groups.has(cat)) groups.set(cat, []); groups.get(cat)!.push(o) }
              return [...groups.entries()].sort((a, b) => a[0].localeCompare(b[0])).map(([cat, opts]) => (
                <optgroup key={cat} label={cat}>{opts.map((o) => (<option key={o.value} value={o.value}>{o.label}</option>))}</optgroup>
              ))
            })()}
          </select>
        )}
        <label style={{ fontSize: 12, color: '#999' }} title="Tool-Aufrufe und -Ergebnisse anzeigen"><input type="checkbox" checked={showDetails} onChange={(e) => {
          setShowDetails(e.target.checked)
          localStorage.setItem('qoc.showDetails', String(e.target.checked))
          // The toggle must apply to the loaded history, not only to live events.
          if (sessionIdRef.current) void loadMessages(sessionIdRef.current)
        }} /> Tool-Details</label>
        {isExpert && (
          <label style={{ fontSize: 12, color: '#999' }}><input type="checkbox" checked={showLlm} onChange={(e) => { setShowLlm(e.target.checked); localStorage.setItem('qoc.showLlm', String(e.target.checked)); if (e.target.checked) layout.togglePanel('llm') }} /> LLM</label>
        )}
        <span style={{ fontSize: 12, color: '#999' }}>Status: <span style={{ color: statusColor }}>{status}</span></span>
        <span style={{ fontSize: 12, color: '#999' }}>Fragen: {questions.length}</span>
      </header>

      <div className="chat-main">
        {/* chat panel */}
        <div className="chat-panel">
          {isExpert ? (
            <>
              <div className={'chat-lasttask' + (lastTaskExpanded ? ' expanded' : '')} style={lastTaskExpanded ? undefined : { height: lastTaskH, flex: '0 0 auto' }}>
                <textarea readOnly value={lastTask} placeholder="Letzte Aufgabe…" rows={2} />
                <button className="chat-ta-toggle" onClick={() => setLastTaskExpanded((v) => !v)} title="Expand">⤢</button>
              </div>
              <Splitter orientation="horizontal" onDrag={(d) => setLastTaskH((h) => Math.max(40, h + d))} />
            </>
          ) : null}
          <div className="chat-messages" ref={messagesRef} onScroll={onMessagesScroll}>
            {messages.length === 0 ? <p style={{ color: '#999' }}>Keine Nachrichten.</p> : (
              <>
                {messages.length > visibleMessages.length ? <button onClick={() => setMessageWindow((w) => w + 100)} style={{ marginBottom: 8, fontSize: 11 }}>Ältere Nachrichten laden ({messages.length - visibleMessages.length})</button> : null}
                {visibleMessages.map((m) => (
              <div key={m.id} className={'chat-msg ' + m.role} style={{ alignSelf: m.role === 'user' ? 'flex-end' : 'flex-start' }}>
                <div className="meta">{m.role} {m.time ? '· ' + m.time : ''}</div>
                <div style={{ color: roleClass(m.role), whiteSpace: 'pre-wrap', wordBreak: 'break-word' }} dangerouslySetInnerHTML={{ __html: renderMarkdown(m.text) }} />
              </div>
            ))}
              </>
            )}
          </div>
          <Splitter orientation="horizontal" onDrag={(d) => setInputH((h) => Math.max(40, h - d))} />
          <div className={'chat-inputbar' + (inputExpanded ? ' expanded' : '')} style={inputExpanded ? undefined : { height: inputH, flex: '0 0 auto' }}>
            <button className="chat-ta-toggle" onClick={() => setInputExpanded((v) => !v)} title="Expand">⤢</button>
            <textarea
              data-testid="chat-input"
              value={input} onChange={(e) => setInput(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && !e.shiftKey && !e.ctrlKey && !e.metaKey && !e.altKey) { e.preventDefault(); void send() }
                else if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) { e.preventDefault(); void send() }
              }}
              placeholder="Prompt eingeben…" rows={2}
            />
            <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
              <button data-testid="chat-send" onClick={() => void send()} disabled={sending || !sessionId || !input.trim()} style={{ ...btnPrimary('Senden', sending || !sessionId || !input.trim()), touchAction: 'manipulation' }}>
                {sending ? 'Läuft…' : 'Senden'}
              </button>
              <button data-testid="chat-interrupt" onClick={() => void interrupt()} disabled={!sessionId} style={{ ...btnDanger('Stop', !sessionId), touchAction: 'manipulation' }}>Stop</button>
            </div>
          </div>
        </div>

        {/* splitter */}
        {!isMobile ? <Splitter orientation="vertical" onDrag={layout.resizeSide} disabled={false} /> : null}

        {/* side */}
        <aside ref={(el) => { sideRef.current = el }} className={'chat-side' + (isMobile && mobileOpen ? ' open' : '')} style={{ width: isMobile ? undefined : layout.sideWidth, flex: isMobile ? undefined : '0 0 auto' }}>
          {isMobile ? <button className="chat-close-side" onClick={() => setMobileOpen(false)} title="Schließen">×</button> : null}
          {panelIds.map((pid, idx) => {
            const isLast = idx === panelIds.length - 1
            return (
              <div key={pid} style={{ display: 'contents' }}>
                {renderPanel(pid, panelCtx)}
                {!isLast && !isMobile ? (
                  <Splitter orientation="horizontal" onDrag={(d) => layout.resizePanels(idx, panelIds, d)} disabled={layout.collapsed[panelIds[idx]] || layout.collapsed[panelIds[idx + 1]]} />
                ) : null}
              </div>
            )
          })}
        </aside>
      </div>

      {isMobile ? (
        <>
          <button className="chat-toggle-side" onClick={() => setMobileOpen((v) => !v)} title="Dateien anzeigen" aria-label="Dateien anzeigen">‹</button>
          <div className={'chat-backdrop' + (mobileOpen ? ' open' : '')} onClick={() => setMobileOpen(false)} />
        </>
      ) : null}

      {pendingPermission ? (
        <div style={{ position: 'fixed', inset: 0, background: 'rgba(0,0,0,0.6)', display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 100 }}>
          <div style={{ background: '#1e1e1e', border: '1px solid #333', borderRadius: 8, padding: 16, width: 420, maxWidth: '90vw' }}>
            <h3 style={{ color: '#5bc0de', marginTop: 0 }}>Permission required</h3>
            <p style={{ color: '#d4d4d4', fontSize: 13 }}>{pendingPermission.action}</p>
            <div style={{ fontSize: 11, color: '#999', whiteSpace: 'pre-wrap', wordBreak: 'break-all', marginBottom: 8 }}>{(pendingPermission.resources || []).join('\n')}</div>
            {pendingPermission.message ? <p style={{ fontSize: 11, color: '#555' }}>{pendingPermission.message}</p> : null}
            <div style={{ display: 'flex', gap: 8, justifyContent: 'flex-end' }}>
              <button onClick={() => void replyPermission('REJECT')} style={btnDanger('Ablehnen', false)}>Ablehnen</button>
              <button onClick={() => void replyPermission('ONCE')} style={btnStyle}>Einmal</button>
              <button onClick={() => void replyPermission('ALWAYS')} style={btnPrimary('Immer', false)}>Immer</button>
            </div>
          </div>
        </div>
      ) : null}
    </div>
  )
}

// helper to render a panel by id
function renderPanel(id: PanelId, ctx: any) {
  const { tasks, questions, events, processes, currentDir, setCurrentDir, currentFile, setCurrentFile, showLlm } = ctx
  switch (id) {
    case 'files':
      return (
        <CollapsiblePanel id={id} title={'Arbeitsverzeichnis: ' + (currentDir === '.' ? '.' : currentDir)} collapsed={ctx.collapsed?.[id] ?? false} onToggle={ctx.togglePanel} height={ctx.isMobile ? undefined : (ctx.heights?.[id] ?? 180)}>
          <FileTreePanel path={currentDir} onPathChange={setCurrentDir} onOpenFile={setCurrentFile} selected={currentFile ?? ''} />
        </CollapsiblePanel>
      )
    case 'viewer':
      return (
        <CollapsiblePanel id={id} title="Datei" collapsed={ctx.collapsed?.[id] ?? false} onToggle={ctx.togglePanel} actions={null} height={ctx.isMobile ? undefined : (ctx.heights?.[id] ?? 160)}>
          <FileViewerPanel filePath={currentFile} />
        </CollapsiblePanel>
      )
    case 'tasks':
      return (
        <CollapsiblePanel id={id} title="Subagents" collapsed={ctx.collapsed?.[id] ?? false} onToggle={ctx.togglePanel} height={ctx.isMobile ? undefined : (ctx.heights?.[id] ?? 140)}>
          <div style={{ fontSize: 12 }}>
            {tasks.length === 0 ? <p style={{ color: '#999' }}>No subagent runs.</p> : tasks.map((t: TaskInfo) => (
              <div key={t.id} style={{ marginBottom: 6, padding: 6, border: '1px solid #333', borderRadius: 4 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                  <strong>{t.agent || 'subagent'}</strong>
                  <span style={{ color: t.state === 'running' ? '#d29922' : t.state === 'completed' || t.state === 'succeeded' ? '#3fb950' : '#f85149' }}>{t.state}</span>
                </div>
                {t.text ? <div style={{ fontSize: 11, color: '#999', marginTop: 4, whiteSpace: 'pre-wrap' }}>{t.text.slice(0, 300)}</div> : null}
                {t.error ? <div style={{ fontSize: 11, color: '#f85149', marginTop: 4 }}>{t.error}</div> : null}
              </div>
            ))}
            <div style={{ marginTop: 8, paddingTop: 8, borderTop: '1px solid #333' }}>
              <strong style={{ fontSize: 11 }}>Shell processes</strong>
              {processes.length === 0 ? <p style={{ color: '#999', fontSize: 11 }}>No background shells.</p> : processes.map((p: ProcessInfo) => (
                <div key={p.id} style={{ marginBottom: 6, padding: 6, border: '1px solid #333', borderRadius: 4 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                    <strong style={{ fontSize: 11 }}>{p.command || p.id}</strong>
                    <span style={{ color: p.state === 'running' ? '#d29922' : p.state === 'completed' ? '#3fb950' : '#f85149', fontSize: 11 }}>{p.state}</span>
                  </div>
                  {p.stdout ? <div style={{ fontSize: 10, color: '#999', marginTop: 4, whiteSpace: 'pre-wrap' }}>{p.stdout.slice(0, 200)}</div> : null}
                </div>
              ))}
            </div>
          </div>
        </CollapsiblePanel>
      )
    case 'questions':
      return (
        <CollapsiblePanel id={id} title={'Fragen (' + (ctx.questions?.length ?? 0) + ')'} collapsed={ctx.collapsed?.[id] ?? false} onToggle={ctx.togglePanel} height={ctx.isMobile ? undefined : (ctx.heights?.[id] ?? 140)}>
          <div style={{ fontSize: 12 }}>
            {(ctx.questions ?? []).length === 0 ? <p style={{ color: '#999' }}>Keine offenen Fragen.</p> : (ctx.questions ?? []).map((q: QuestionInfo) => (
              <div key={q.id} style={{ marginBottom: 8, padding: 6, border: '1px solid #333', borderRadius: 4 }}>
                <div style={{ color: '#5bc0de', marginBottom: 4, fontSize: 11 }}>Session {q.sessionId.slice(0, 12)}…</div>
                {(q.questions || []).map((entry, index) => (
                  <div key={index} style={{ marginBottom: 6 }}>
                    <div style={{ marginBottom: 4 }}>{entry.question}</div>
                    {entry.options?.map((opt) => (
                      <label key={opt.label} style={{ display: 'block', fontSize: 11, margin: '2px 0' }}>
                        <input type={entry.multiple ? 'checkbox' : 'radio'} name={'q_' + q.id + '_' + index} value={opt.label}
                          checked={(ctx.questionSelected?.[q.id] || []).includes(opt.label)}
                          onChange={(e) => {
                            const cur = ctx.questionSelected?.[q.id] || []
                            if (entry.multiple) ctx.setQuestionSelected((prev: any) => ({ ...prev, [q.id]: e.target.checked ? [...cur, opt.label] : cur.filter((v: string) => v !== opt.label) }))
                            else ctx.setQuestionSelected((prev: any) => ({ ...prev, [q.id]: [opt.label] }))
                          }} style={{ marginRight: 4 }} />
                        {opt.label}{opt.description ? ' – ' + opt.description : ''}
                      </label>
                    ))}
                    <textarea value={ctx.questionText?.[q.id] || ''} onChange={(e) => ctx.setQuestionText((prev: any) => ({ ...prev, [q.id]: e.target.value }))} placeholder="Antwort (optional)…" rows={2}
                      style={{ width: '100%', marginTop: 4, background: '#0b0d12', color: '#d4d4d4', border: '1px solid #333', borderRadius: 4, padding: 4, fontSize: 11 }} />
                  </div>
                ))}
                <button onClick={() => void ctx.replyQuestion(q)} style={btnStyle}>Antworten</button>
              </div>
            ))}
          </div>
        </CollapsiblePanel>
      )
    case 'events':
      return (
        <CollapsiblePanel id={id} title="Ereignisse" collapsed={ctx.collapsed?.[id] ?? false} onToggle={ctx.togglePanel} height={ctx.isMobile ? undefined : (ctx.heights?.[id] ?? 140)}>
          <div className="chat-logs">
            {events.length === 0 ? <p style={{ color: '#999' }}>Keine Ereignisse.</p> : events.map((ev: string, i: number) => (
              <div key={i} style={{ marginBottom: 2 }}>{ev}</div>
            ))}
          </div>
        </CollapsiblePanel>
      )
    case 'llm':
      return showLlm ? (
        <CollapsiblePanel id={id} title="LLM-Trace" collapsed={ctx.collapsed?.[id] ?? false} onToggle={ctx.togglePanel} height={ctx.isMobile ? undefined : (ctx.heights?.[id] ?? 140)}>
          <LlmTracePanel active={!ctx.collapsed?.[id]} />
        </CollapsiblePanel>
      ) : null
    default:
      return null
  }
}

// Context passed to renderPanel — keep in sync
// We'll instead call renderPanel with proper context by wrapping. To avoid
// prop drilling complexity, the panels above reference ctx fields; ensure
// ChatPage passes them. The actual call site builds ctx:
// (see inline in JSX below)

// --- small style helpers ---
const selStyle: React.CSSProperties = { background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, padding: '4px 8px', fontSize: 12 }
const btnStyle: React.CSSProperties = { background: '#0b0d12', border: '1px solid #333', color: '#d4d4d4', cursor: 'pointer', borderRadius: 4, padding: '4px 8px', fontSize: 12 }

function btnPrimary(label: string, disabled: boolean): React.CSSProperties { return { padding: '6px 12px', background: '#337ab7', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', opacity: disabled ? 0.5 : 1 } }
function btnDanger(label: string, disabled: boolean): React.CSSProperties { return { padding: '6px 12px', background: '#c0392b', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', opacity: disabled ? 0.5 : 1 } }

// (vertical resize handled via Splitter + lastTaskH/inputH state above)