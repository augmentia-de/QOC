import { useState, useEffect } from 'react'

export type FieldDef = {
  name: string
  label: string
  type: 'text' | 'number' | 'textarea' | 'select' | 'checkbox' | 'password'
  options?: string[]
  min?: number
  max?: number
  placeholder?: string
}

// Node-specific field definitions for deterministic nodes
export const NODE_FIELD_DEFS: Record<string, FieldDef[]> = {
  'agent_followup': [
    { name: 'sessionRef', label: 'Session Ref (Agent Node ID)', type: 'text', placeholder: 'n_domain_builder' },
    { name: 'agentRef', label: 'Agent Ref', type: 'text', placeholder: 'agent_domain_builder' },
    { name: 'feedbackRef', label: 'Feedback Ref (Validator Node ID)', type: 'text', placeholder: 'n_validator' },
    { name: 'followUpPrompt', label: 'Follow-up Prompt', type: 'textarea', placeholder: 'The previous output was incomplete...' },
  ],
  // Core nodes
  'mcp_call': [
    { name: 'mcpServer', label: 'MCP Server', type: 'text', placeholder: 'server-name' },
    { name: 'mcpTool', label: 'MCP Tool', type: 'text', placeholder: 'tool-name' },
    { name: 'args', label: 'Arguments (JSON)', type: 'textarea' },
  ],
  'rest_call': [
    { name: 'url', label: 'URL', type: 'text', placeholder: 'https://api.example.com/endpoint' },
    { name: 'method', label: 'Method', type: 'select', options: ['GET', 'POST', 'PUT', 'DELETE', 'PATCH'] },
    { name: 'headers', label: 'Headers (JSON)', type: 'textarea' },
    { name: 'body', label: 'Request Body', type: 'textarea' },
    { name: 'timeout_ms', label: 'Timeout (ms)', type: 'number', min: 1000, max: 300000 },
  ],
  'inject': [
    { name: 'injectRefs', label: 'Inject References', type: 'textarea', placeholder: 'node1,node2' },
  ],
  'compact': [
    { name: 'mode', label: 'Mode', type: 'select', options: ['truncate', 'summarize', 'extract'] },
    { name: 'maxTokens', label: 'Max Tokens', type: 'number', min: 100 },
  ],
  'loop': [
    { name: 'maxIterations', label: 'Max Iterations', type: 'number', min: 1, max: 100 },
    { name: 'exitCondition', label: 'Exit Condition', type: 'text', placeholder: 'status == "DONE"' },
  ],
  'hitl': [
    { name: 'assignee', label: 'Assignee', type: 'text', placeholder: 'human' },
    { name: 'approvalMessage', label: 'Approval Message', type: 'textarea' },
  ],
  'subworkflow': [
    { name: 'workflowRef', label: 'Workflow Reference', type: 'text', placeholder: 'sub_workflow_id' },
  ],
  'classify': [
    { name: 'modelName', label: 'Model Name', type: 'text', placeholder: 'jev-latest' },
    { name: 'baseUrl', label: 'Base URL', type: 'text' },
    { name: 'input', label: 'Input', type: 'text' },
  ],
  'node_http_request': [
    { name: 'url', label: 'URL', type: 'text', placeholder: 'https://api.example.com/endpoint' },
    { name: 'method', label: 'Method', type: 'select', options: ['GET', 'POST', 'PUT', 'DELETE', 'PATCH'] },
    { name: 'timeout_seconds', label: 'Timeout (s)', type: 'number', min: 1, max: 300 },
    { name: 'retries', label: 'Retries', type: 'number', min: 0, max: 5 },
    { name: 'body', label: 'Request Body', type: 'textarea' },
    { name: 'headers', label: 'Headers (JSON)', type: 'textarea' },
  ],
  'node_json_validator': [
    { name: 'schema', label: 'JSON Schema', type: 'textarea', placeholder: '{"type": "object", ...}' },
    { name: 'data', label: 'Data (JSON)', type: 'textarea' },
  ],
  'node_email_sender': [
    { name: 'smtp_host', label: 'SMTP Host', type: 'text', placeholder: 'smtp.example.com' },
    { name: 'smtp_port', label: 'SMTP Port', type: 'number', min: 1, max: 65535 },
    { name: 'from', label: 'From', type: 'text' },
    { name: 'to', label: 'To', type: 'text' },
    { name: 'subject', label: 'Subject', type: 'text' },
    { name: 'body', label: 'Body', type: 'textarea' },
    { name: 'tls', label: 'Use TLS', type: 'checkbox' },
  ],
  'node_file_reader': [
    { name: 'path', label: 'File Path', type: 'text', placeholder: './data/input.txt' },
    { name: 'encoding', label: 'Encoding', type: 'text', placeholder: 'UTF-8' },
  ],
  'node_file_writer': [
    { name: 'path', label: 'File Path', type: 'text', placeholder: './output.txt' },
    { name: 'content', label: 'Content', type: 'textarea' },
    { name: 'encoding', label: 'Encoding', type: 'text', placeholder: 'UTF-8' },
    { name: 'append', label: 'Append', type: 'checkbox' },
  ],
  'node_database_query': [
    { name: 'jdbc_url', label: 'JDBC URL', type: 'text', placeholder: 'jdbc:postgresql://localhost:5432/db' },
    { name: 'username', label: 'Username', type: 'text' },
    { name: 'password', label: 'Password', type: 'password' },
    { name: 'query', label: 'SQL Query', type: 'textarea' },
  ],
  'node_scheduled_trigger': [
    { name: 'cron', label: 'Cron', type: 'text', placeholder: '0 9 * * MON-FRI' },
    { name: 'interval_seconds', label: 'Interval (s)', type: 'number', min: 0 },
    { name: 'at', label: 'At (ISO datetime)', type: 'text', placeholder: '2026-12-01T09:00:00+01:00' },
    { name: 'delay_seconds', label: 'Delay (s)', type: 'number', min: 0 },
    { name: 'recurring', label: 'Recurring', type: 'checkbox' },
    { name: 'input_path', label: 'Input Path', type: 'text', placeholder: './schedule.json' },
    { name: 'timezone', label: 'Timezone', type: 'text', placeholder: 'Europe/Berlin (default: system)' },
  ],
  'scheduled_trigger': [
    { name: 'cron', label: 'Cron', type: 'text', placeholder: '0 9 * * MON-FRI' },
    { name: 'interval_seconds', label: 'Interval (s)', type: 'number', min: 0 },
    { name: 'at', label: 'At (ISO datetime)', type: 'text', placeholder: '2026-12-01T09:00:00+01:00' },
    { name: 'delay_seconds', label: 'Delay (s)', type: 'number', min: 0 },
    { name: 'recurring', label: 'Recurring', type: 'checkbox' },
    { name: 'input_path', label: 'Input Path', type: 'text', placeholder: './schedule.json' },
    { name: 'timezone', label: 'Timezone', type: 'text', placeholder: 'Europe/Berlin (default: system)' },
  ],
  'guard': [
    { name: 'condition', label: 'Condition', type: 'text', placeholder: 'status == "OK"' },
    { name: 'timeout_ms', label: 'Timeout (ms)', type: 'number', min: 0 },
  ],
}

// Aliases for node types without 'node_' prefix
const ALIASES: Record<string, string> = {
  'http_request': 'node_http_request',
  'json_validator': 'node_json_validator',
  'email_sender': 'node_email_sender',
  'file_reader': 'node_file_reader',
  'file_writer': 'node_file_writer',
  'database_query': 'node_database_query',
  'scheduled_trigger': 'node_scheduled_trigger',
}

export function getNodeFieldDefs(nodeType: string): FieldDef[] {
  const type = ALIASES[nodeType] || nodeType;
  return NODE_FIELD_DEFS[type] || [];
}

interface NodeConfigPanelProps {
  node: any
  onUpdate: (nodeId: string, args: Record<string, unknown>) => void
}

export function NodeConfigPanel({ node, onUpdate }: NodeConfigPanelProps) {
  if (!node) return null
  const args = (node.data?.args && typeof node.data.args === 'object') ? node.data.args : {}
  const fieldDefs = getNodeFieldDefs(node.type)

  if (fieldDefs.length === 0) {
    return (
      <div className="p-3 text-sm text-gray-500">
        No configurable properties for this node type.
      </div>
    )
  }

  const handleChange = (name: string, value: any) => {
    onUpdate(node.id, { ...args, [name]: value })
  }

  return (
    <div className="node-config-panel p-3 space-y-3">
      <h3 className="text-sm font-bold text-gray-700">{node.data?.title || node.type}</h3>
      <p className="text-xs text-gray-500">{node.id}</p>
      {fieldDefs.map(field => (
        <div key={field.name} className="field-group">
          <label className="block text-xs font-medium text-gray-600 mb-1">{field.label}</label>
          {field.type === 'select' && (
            <select
              className="w-full border rounded px-2 py-1 text-sm"
              value={String(args[field.name] ?? '')}
              onChange={e => handleChange(field.name, e.target.value)}
            >
              {(field.options || []).map(o => <option key={o} value={o}>{o}</option>)}
            </select>
          )}
          {field.type === 'textarea' && (
            <textarea
              className="w-full border rounded px-2 py-1 text-sm font-mono"
              rows={3}
              value={String(args[field.name] ?? '')}
              placeholder={field.placeholder}
              onChange={e => handleChange(field.name, e.target.value)}
            />
          )}
          {field.type === 'checkbox' && (
            <input
              type="checkbox"
              checked={Boolean(args[field.name])}
              onChange={e => handleChange(field.name, e.target.checked)}
            />
          )}
          {field.type === 'number' && (
            <input
              type="number"
              className="w-full border rounded px-2 py-1 text-sm"
              value={String(args[field.name] ?? '')}
              min={field.min}
              max={field.max}
              onChange={e => handleChange(field.name, Number(e.target.value))}
            />
          )}
          {(field.type === 'text' || field.type === 'password') && (
            <input
              type={field.type}
              className="w-full border rounded px-2 py-1 text-sm"
              value={String(args[field.name] ?? '')}
              placeholder={field.placeholder}
              onChange={e => handleChange(field.name, e.target.value)}
            />
          )}
        </div>
      ))}
    </div>
  )
}