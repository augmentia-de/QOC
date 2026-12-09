import { describe, expect, it } from 'vitest';

import { agentToForm, emptyAgentForm, formToAgent, type AgentForm } from './agentConfig';

const fullAgent = {
  id: 'agent_ui_roundtrip_example',
  name: 'Roundtrip Agent',
  version: '1.2.3',
  category: 'example',
  model: 'gpt-4o-mini',
  temperature: 0.27,
  maxTokens: 9000,
  topP: 0.85,
  tools: ['read', 'grep'],
  guardrailsInput: ['pii-redaction'],
  guardrailsOutput: ['secret-scan'],
  hooks: ['audit-log'],
  dataPolicyRules: 'no-customer-data',
  jsonOutput: true,
  active: true,
  systemPrompt: 'Return a structured verdict. Never modify files.',
  responseSchema: {
    type: 'object',
    additionalProperties: false,
    required: ['verdict', 'confidence'],
    properties: {
      verdict: { type: 'string', enum: ['pass', 'fail'] },
      confidence: { type: 'number', minimum: 0, maximum: 1 },
    },
  },
  ownerId: 'local',
  rolesAllowed: ['admin', 'reviewer'],
  mode: 'all',
  skills: ['code-review'],
  maxTurns: 7,
  maxCost: 0.5,
  requiresHITL: true,
  permissions: [{ action: 'read', resource: '*', effect: 'allow' }],
};

describe('agentConfig mapping', () => {
  it('emptyAgentForm has stable defaults', () => {
    const form = emptyAgentForm();
    expect(form.id).toBe('');
    expect(form.version).toBe('1.0.0');
    expect(form.mode).toBe('all');
    expect(form.maxTurns).toBe(10);
    expect(form.maxCost).toBe(1.0);
    expect(form.active).toBe(true);
  });

  it('agentToForm reads the inline workflow payload', () => {
    const form = agentToForm({
      title: 'Roundtrip Agent',
      agentName: 'Roundtrip Agent',
      agentRef: 'agent_roundtrip',
      agentCategory: 'example',
      maxTurns: 7,
      maxCost: 0.5,
      jsonOutput: true,
      responseSchema: fullAgent.responseSchema,
      hooks: ['audit-log'],
      requiresHumanApproval: false,
    });

    expect(form.id).toBe('agent_roundtrip');
    expect(form.name).toBe('Roundtrip Agent');
    expect(form.category).toBe('example');
    expect(form.maxTurns).toBe(7);
    expect(form.maxCost).toBe(0.5);
    expect(form.jsonOutput).toBe(true);
    expect(form.hooks).toBe('audit-log');
    expect(JSON.parse(form.schema)).toEqual(fullAgent.responseSchema);
  });

  it('formToAgent keeps the id when the name changes', () => {
    const form = agentToForm(fullAgent);
    const renamed: AgentForm = { ...form, name: 'Renamed Agent' };
    const saved = formToAgent(renamed);

    expect(saved.id).toBe('agent_ui_roundtrip_example');
    expect(saved.name).toBe('Renamed Agent');
    expect(saved.category).toBe('example');
    expect(saved.maxTurns).toBe(7);
    expect(saved.responseSchema).toEqual(fullAgent.responseSchema);
    expect(saved.guardrailsInput).toEqual(fullAgent.guardrailsInput);
    expect(saved.rolesAllowed).toEqual(fullAgent.rolesAllowed);
  });

  it('load/save/load preserves every configured field', () => {
    const first = agentToForm(fullAgent);
    const second = agentToForm(formToAgent(first));
    expect(second).toEqual(first);
  });

  it('invalid or empty schemas are represented as null', () => {
    expect(formToAgent({ ...emptyAgentForm(), schema: 'not json' }).responseSchema).toBeNull();
    expect(formToAgent({ ...emptyAgentForm(), schema: '[]' }).responseSchema).toBeNull();
  });
});
