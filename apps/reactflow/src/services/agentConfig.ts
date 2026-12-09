// One mapping between the persisted Agent JSON and the edit form.
// Loading and saving must stay symmetrical: a round trip may not invent,
// rename or drop fields.

export type AgentForm = {
  id: string;
  name: string;
  version: string;
  category: string;
  model: string;
  temperature: number;
  maxTokens: number;
  topP: number;
  permissions: string;
  prompt: string;
  jsonOutput: boolean;
  schema: string;
  tools: string[];
  permissionRules: { action: string; resource: string; effect: string }[];
  permissionPreset: string;
  guardrailsInput: string;
  guardrailsOutput: string;
  hooks: string;
  dataPolicyRules: string;
  mode: string;
  skills: string;
  ownerId: string;
  maxTurns: number;
  maxCost: number;
  active: boolean;
  requiresHITL: boolean;
};

const text = (value: unknown, fallback = ''): string =>
  value === null || value === undefined ? fallback : String(value);

const num = (value: unknown, fallback: number): number => {
  const n = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(n) ? n : fallback;
};

const list = (value: unknown): string[] => {
  if (Array.isArray(value)) return value.map((v) => text(v)).filter(Boolean);
  if (typeof value === 'string') {
    return value.split(',').map((v) => v.trim()).filter(Boolean);
  }
  return [];
};

const joinList = (value: unknown): string => list(value).join(', ');

const schemaText = (value: unknown): string => {
  if (value === null || value === undefined || value === '') return '';
  if (typeof value === 'string') return value;
  try { return JSON.stringify(value, null, 2); } catch { return ''; }
};

const schemaValue = (value: string): Record<string, unknown> | null => {
  if (!value || !value.trim()) return null;
  try {
    const parsed = JSON.parse(value);
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : null;
  } catch {
    return null;
  }
};

export function emptyAgentForm(): AgentForm {
  return {
    id: '', name: '', version: '1.0.0', category: '', model: '',
    temperature: 0.3, maxTokens: 4096, topP: 1.0,
    permissions: '', prompt: '', jsonOutput: false, schema: '',
    tools: [], permissionRules: [], permissionPreset: '',
    guardrailsInput: '', guardrailsOutput: '', hooks: '', dataPolicyRules: '',
    mode: 'all', skills: '', ownerId: '', maxTurns: 10, maxCost: 1.0,
    active: true, requiresHITL: false,
  };
}

/** Persisted Agent JSON (or an equivalent node payload) → edit form. */
export function agentToForm(a: any): AgentForm {
  const base = emptyAgentForm();
  if (!a || typeof a !== 'object') return base;
  return {
    id: text(a.id || a.agentRef),
    name: text(a.name || a.agentName || a.title || a.id || a.agentRef),
    version: text(a.version, '1.0.0'),
    category: text(a.category || a.agentCategory),
    model: text(a.model),
    temperature: num(a.temperature, base.temperature),
    maxTokens: num(a.maxTokens, base.maxTokens),
    topP: num(a.topP, base.topP),
    permissions: joinList(a.rolesAllowed),
    prompt: text(a.systemPrompt || a.prompt),
    jsonOutput: Boolean(a.jsonOutput),
    schema: schemaText(a.responseSchema ?? a.schema ?? a.outputContract),
    tools: list(a.tools),
    permissionRules: Array.isArray(a.permissions)
      ? a.permissions.filter((r: any) => r && typeof r === 'object')
      : [],
    permissionPreset: text(a.permissionPreset),
    guardrailsInput: joinList(a.guardrailsInput),
    guardrailsOutput: joinList(a.guardrailsOutput),
    hooks: joinList(a.hooks),
    dataPolicyRules: text(a.dataPolicyRules),
    mode: text(a.mode, 'all') || 'all',
    skills: joinList(a.skills),
    ownerId: text(a.ownerId),
    maxTurns: num(a.maxTurns, base.maxTurns),
    maxCost: num(a.maxCost, base.maxCost),
    active: a.active !== false,
    requiresHITL: Boolean(a.requiresHITL ?? a.requiresHumanApproval),
  };
}

/** Edit form → persisted Agent JSON. The id is carried through untouched. */
export function formToAgent(f: AgentForm): any {
  return {
    id: f.id || f.name,
    name: f.name,
    version: f.version || '1.0.0',
    category: f.category,
    model: f.model,
    temperature: f.temperature,
    maxTokens: f.maxTokens,
    topP: f.topP,
    tools: [...f.tools],
    guardrailsInput: list(f.guardrailsInput),
    guardrailsOutput: list(f.guardrailsOutput),
    hooks: list(f.hooks),
    dataPolicyRules: f.dataPolicyRules || '',
    jsonOutput: f.jsonOutput,
    active: f.active,
    systemPrompt: f.prompt.trim() ? f.prompt : 'You are an agent. Use your available tools to fulfill the task.',
    responseSchema: schemaValue(f.schema),
    ownerId: f.ownerId,
    rolesAllowed: list(f.permissions).length ? list(f.permissions) : ['*'],
    mode: f.mode || 'all',
    skills: list(f.skills),
    maxTurns: f.maxTurns,
    maxCost: f.maxCost,
    requiresHITL: f.requiresHITL,
    permissions: [...f.permissionRules],
  };
}
