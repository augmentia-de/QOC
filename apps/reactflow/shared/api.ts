import { apiFetch } from './auth'

const BASE = '/api'

export interface RequestOptions extends RequestInit {
  // Convenience for callers that build query strings themselves.
}

async function request(path: string, options: RequestOptions = {}): Promise<any> {
  const token = (typeof sessionStorage !== 'undefined' ? (sessionStorage.getItem('qoc.accessToken') || sessionStorage.getItem('qoc.idToken') || '') : '')
  const headers = new Headers(options.headers || {})
  if (token) headers.set('Authorization', 'Bearer ' + token)
  const response = await fetch(BASE + path, { ...options, headers })
  if (!response.ok) {
    const text = await response.text().catch(() => '')
    if (text) {
      try {
        const parsed = JSON.parse(text)
        throw new Error(parsed?.message || parsed?.error || text)
      } catch (e) {
        if (e instanceof Error && e.message !== text) throw e
        throw new Error(text || response.statusText || ('HTTP ' + response.status))
      }
    }
    throw new Error(response.statusText || ('HTTP ' + response.status))
  }
  if (response.status === 204) return null
  const contentType = response.headers.get('content-type') || ''
  if (contentType.includes('application/json')) {
    const text = await response.text().catch(() => '')
    if (!text) return null
    try { return JSON.parse(text) } catch { return text }
  }
  return response.text()
}

function query(params: Record<string, string | number | boolean | null | undefined>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value === null || value === undefined) continue
    search.set(key, String(value))
  }
  const text = search.toString()
  return text ? '?' + text : ''
}

export const Api = {
  workflows: {
    list: () => request('/workflows'),
    get: (id: string) => request('/workflows/' + encodeURIComponent(id)),
    save: (id: string, def: unknown) => request('/workflows/' + encodeURIComponent(id), {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(def),
    }),
    create: (def: unknown) => request('/workflows', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(def),
    }),
    delete: (id: string) => request('/workflows/' + encodeURIComponent(id), { method: 'DELETE' }),
  },
  agents: {
    list: () => request('/agents'),
    get: (id: string) => request('/agents/' + encodeURIComponent(id)),
    save: (id: string, agent: unknown) => request('/agents/' + encodeURIComponent(id), {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(agent),
    }),
    create: (agent: unknown) => request('/agents', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(agent),
    }),
    delete: (id: string) => request('/agents/' + encodeURIComponent(id), { method: 'DELETE' }),
    permissionCheck: (agent: unknown) => request('/agents/permission-check', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(agent),
    }),
  },
}

export const QocApi = {
  ...Api,
  workflows: {
    ...Api.workflows,
    validate: (def: unknown) => request('/workflows/validate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(def),
    }),
    run: (def: unknown, input: string) => request('/workflows/run', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ workflow: def, input }),
    }),
    runById: (id: string, body: unknown) => request('/workflows/' + encodeURIComponent(id) + '/run', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body || {}),
    }),
    generate: (prompt: string) => request('/workflows/generate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt }),
    }),
    versions: (id: string) => request('/workflows/' + encodeURIComponent(id) + '/versions'),
    version: (id: string, version: string) => request(
      '/workflows/' + encodeURIComponent(id) + '/versions/' + encodeURIComponent(version),
    ),
  },
  agents: {
    ...Api.agents,
  },
  mcpClient: {
    listServers: () => request('/mcp-client/servers'),
    getServerTools: (name: string) => request('/mcp-client/servers/' + encodeURIComponent(name) + '/tools'),
    reloadServer: (name: string) => request('/mcp-client/servers/' + encodeURIComponent(name) + '/reload', { method: 'POST' }),
    addServer: (config: unknown) => request('/mcp-client/servers', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(config),
    }),
    removeServer: (name: string) => request('/mcp-client/servers/' + encodeURIComponent(name), { method: 'DELETE' }),
    listTools: () => request('/mcp-client/tools'),
  },
  health: {
    check: () => request('/health'),
  },
  config: {
    reload: () => request('/config/reload', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: '{}',
    }),
  },
  memory: {
    list: (params: { entity?: string; relation?: string; text?: string; includeRetired?: boolean; limit?: number } = {}) =>
      request('/memory/facts' + query(params)),
    create: (fact: unknown) => request('/memory/facts', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(fact),
    }),
    retire: (id: string, body: { reason?: string; supersededBy?: string } = {}) =>
      request('/memory/facts/' + encodeURIComponent(id) + '/retire', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      }),
    delete: (id: string) => request('/memory/facts/' + encodeURIComponent(id), { method: 'DELETE' }),
    purge: () => request('/memory/facts?confirm=true', { method: 'DELETE' }),
    retirements: (limit = 100) => request('/memory/retirements' + query({ limit })),
    consolidate: () => request('/memory/consolidate', { method: 'POST' }),
    exportFacts: () => request('/memory/export'),
    importFacts: (facts: unknown[]) => request('/memory/import', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(facts),
    }),
    importMarkdown: (text: string, source = 'ui') => request('/memory/import-markdown', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ text, source }),
    }),
    extract: (text: string, source = 'ui', tier = 0) => request('/memory/extract', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ text, source, tier }),
    }),
  },
  schema: {
    fromJava: (source: string) => request('/schema/from-java', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ source }),
    }),
    fromOpenApi: (spec: string, schemaName?: string) => request('/schema/from-openapi', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ spec, schemaName }),
    }),
    fromYaml: (yaml: string, schemaName?: string) => request('/schema/from-yaml', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ yaml, schemaName }),
    }),
    validate: (schema: unknown) => request('/schema/validate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ schema }),
    }),
  },
}

export const Teams = {
  list: () => request('/teams'),
  get: (teamId: string) => request('/teams/' + encodeURIComponent(teamId)),
  /** Pack content for the team wizard: slots, asks, texts. Never authority. */
  pack: (packId: string) => request('/teams/packs/' + encodeURIComponent(packId)),
  preview: (spec: unknown) => request('/teams/preview', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(spec),
  }),
  /** Apply is idempotent per key; the caller generates one UUID per attempt. */
  create: (spec: unknown, idempotencyKey: string) => request('/teams', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey },
    body: JSON.stringify(spec),
  }),
  undo: (teamId: string, creationId: string) =>
    request('/teams/' + encodeURIComponent(teamId) + '/undo?creation=' + encodeURIComponent(creationId), {
      method: 'POST',
    }),
  /** Deletes a team; with deleteAgents its member agents are removed too. */
  remove: (teamId: string, deleteAgents: boolean) =>
    request('/teams/' + encodeURIComponent(teamId) + '?agents=' + (deleteAgents ? 'true' : 'false'), {
      method: 'DELETE',
    }),
  /** Pending hire proposals of one team: the owner's inbox. */
  hires: (teamId: string) => request('/teams/' + encodeURIComponent(teamId) + '/hires'),
  /** Catalogue agents the caller may use as members, with tools and persistence flag. */
  agents: (projectId: string) => request('/teams/agents?project=' + encodeURIComponent(projectId)),
  /** Prompt and requested tools of one team member (tools are host-clamped). */
  updateMember: (teamId: string, agentId: string, update: { prompt: string; tools: string[] }) =>
    request('/teams/' + encodeURIComponent(teamId) + '/members/' + encodeURIComponent(agentId), {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(update),
    }),
  decideHire: (hireId: string, accept: boolean) =>
    request('/teams/hires/' + encodeURIComponent(hireId) + '/decision?accept=' + (accept ? 'true' : 'false'), {
      method: 'POST',
    }),
  route: (teamId: string, prompt: string) =>
    request('/teams/' + encodeURIComponent(teamId) + '/route', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt }),
    }),
  answer: (teamId: string, prompt: string, hint?: { kind: string; speakers?: string[]; reason?: string }) =>
    request('/teams/' + encodeURIComponent(teamId) + '/answer', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt, hint }),
    }),
  discuss: (teamId: string, prompt: string) =>
    request('/teams/' + encodeURIComponent(teamId) + '/discuss', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt }),
    }),
  delegate: (teamId: string, prompt: string) =>
    request('/teams/' + encodeURIComponent(teamId) + '/delegate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt }),
    }),
  openSession: (teamId: string) => request('/teams/' + encodeURIComponent(teamId) + '/sessions', {
    method: 'POST',
  }),
  session: (sessionId: string) => request('/teams/sessions/' + encodeURIComponent(sessionId)),
}

export const Sessions = {
  list: () => request('/session'),
  get: (id: string) => request('/session/' + encodeURIComponent(id)),
  create: (body: unknown = {}) => request('/session', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  }),
  delete: (id: string) => request('/session/' + encodeURIComponent(id), { method: 'DELETE' }),
  switchAgent: (id: string, agent: string) => request('/session/' + encodeURIComponent(id) + '/agent', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ agent }),
  }),
  prompt: (id: string, text: string) => request('/session/' + encodeURIComponent(id) + '/prompt', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ text }),
  }),
  interrupt: (id: string) => request('/session/' + encodeURIComponent(id) + '/interrupt', { method: 'POST' }),
  running: (id: string) => request('/session/' + encodeURIComponent(id) + '/running'),
  messages: (id: string, details = true) => request('/session/' + encodeURIComponent(id) + '/messages?details=' + (details ? 'true' : 'false')),
  permissions: (id: string, includeChildren = false) => request(
    '/session/' + encodeURIComponent(id) + '/permission' + query({ includeChildren }),
  ),
  replyPermission: (sessionId: string, permissionId: string, reply: string) => request(
    '/session/' + encodeURIComponent(sessionId) + '/permission/' + encodeURIComponent(permissionId) + '/reply',
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ reply }),
    },
  ),
  tasks: (id: string) => request('/session/' + encodeURIComponent(id) + '/tasks'),
  processes: (id: string) => request('/session/' + encodeURIComponent(id) + '/processes'),
  killProcess: (sessionId: string, processId: string) => request(
    '/session/' + encodeURIComponent(sessionId) + '/processes/' + encodeURIComponent(processId) + '/kill',
    { method: 'POST' },
  ),
  cancelTask: (sessionId: string, taskId: string) => request(
    '/session/' + encodeURIComponent(sessionId) + '/tasks/' + encodeURIComponent(taskId) + '/cancel',
    { method: 'POST' },
  ),
  compact: (id: string) => request('/session/' + encodeURIComponent(id) + '/compact', { method: 'POST' }),
  revert: (id: string) => request('/session/' + encodeURIComponent(id) + '/revert', { method: 'POST' }),
  fork: (id: string, boundary?: string) => request('/session/' + encodeURIComponent(id) + '/fork', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(boundary ? { boundary } : {}),
  }),
  tree: (id: string) => request('/session/' + encodeURIComponent(id) + '/tree'),
  title: (id: string, title?: string) => request('/session/' + encodeURIComponent(id) + '/title', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(title ? { title } : {}),
  }),
  command: (id: string, command: string) => request('/session/' + encodeURIComponent(id) + '/command', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ command }),
  }),
}

export const Runs = {
  list: (limit = 50) => request('/workflows/runs' + query({ limit })),
  get: (runId: string) => request('/workflows/runs/' + encodeURIComponent(runId)),
}

export const NodeTypes = {
  list: () => request('/node-types'),
  reload: (mode: 'strict' | 'warn' = 'strict') => request('/node-types/reload?mode=' + encodeURIComponent(mode), {
    method: 'POST',
  }),
}

export const Questions = {
  list: () => request('/questions'),
  reply: (sessionId: string, questionId: string, payload: string | { selected?: string[]; text?: string }) => request(
    '/session/' + encodeURIComponent(sessionId) + '/question/' + encodeURIComponent(questionId) + '/reply',
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(typeof payload === 'string' ? { text: payload } : payload),
    },
  ),
}

export const Files = {
  list: (path = '.') => request('/files' + query({ path })),
  read: (path: string) => request('/file' + query({ path })),
  create: (path: string, content = '') => request('/file', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ path, content }),
  }),
  upload: (path: string, body: Blob | ArrayBuffer | Uint8Array) => apiFetch(BASE + '/file/upload' + query({ path }), {
    method: 'POST',
    headers: { 'Content-Type': 'application/octet-stream' },
    body: body as BodyInit,
  }).then(async (response) => {
    if (!response.ok) {
      const text = await response.text().catch(() => '')
      throw new Error(text || response.statusText || ('HTTP ' + response.status))
    }
    return response.json().catch(() => ({ ok: true }))
  }),
  delete: (path: string) => request('/file' + query({ path }), { method: 'DELETE' }),
  downloadFile: (path: string) => apiFetch(BASE + '/file/download' + query({ path })),
  downloadDirectory: (path: string) => apiFetch(BASE + '/dir/download' + query({ path })),
}

export const Workspace = {
  get: () => request('/workspace'),
  set: (path: string, create = false) => request('/workspace', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ path, create }),
  }),
}

export const Catalog = {
  agents: () => request('/agent'),
  models: () => request('/model'),
  providers: () => request('/provider'),
  tools: () => request('/tool'),
  mcp: () => request('/mcp'),
  a2a: () => request('/a2a'),
}

export const EngineAgents = {
  list: () => request('/agent'),
  get: (name: string) => request('/agent/' + encodeURIComponent(name)),
  create: (name: string, content: string) => request('/agent', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name, content }),
  }),
  update: (name: string, content: string) => request('/agent/' + encodeURIComponent(name), {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ content }),
  }),
  delete: (name: string) => request('/agent/' + encodeURIComponent(name), { method: 'DELETE' }),
}

export const A2A = {
  listAgents: (refresh = false) => request('/a2a/agents' + (refresh ? '?refresh=true' : '')),
  call: (body: unknown) => request('/a2a', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  }),
}

export const LlmTrace = {
  get: (tail = 1600, limit = 1600) => request('/llm/trace' + query({ tail, limit })),
}

export async function backendAvailable(): Promise<boolean> {
  try {
    const response = await apiFetch(BASE + '/workflows')
    return response.ok
  } catch {
    return false
  }
}

export default QocApi