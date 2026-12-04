import { NodeTypes } from '@shared/api'

export type NodeFieldDef = {
  name: string
  label?: string
  type?: 'text' | 'number' | 'textarea' | 'select' | 'checkbox' | 'password' | string
  options?: string[]
  min?: number
  max?: number
  placeholder?: string
  default?: unknown
  required?: boolean
}

export type NodeTypeDescriptor = {
  id: string
  type?: string
  displayName?: string
  description?: string
  handler?: string
  defaults?: Record<string, unknown>
  aliases?: string[]
  version?: number
  enabled?: boolean
  deprecated?: boolean
  inputSchema?: Record<string, unknown> | null
  outputSchema?: Record<string, unknown> | null
  ui?: {
    icon?: string
    category?: string
    ports?: Record<string, boolean>
    fields?: NodeFieldDef[]
  } | null
  allowedStatuses?: string[]
}

export async function listNodeTypes(): Promise<NodeTypeDescriptor[]> {
  const body = await NodeTypes.list()
  return Array.isArray(body?.data) ? body.data : []
}

export async function reloadNodeTypes(mode: 'strict' | 'warn' = 'strict') {
  return NodeTypes.reload(mode)
}

export function findDescriptor(
  descriptors: NodeTypeDescriptor[],
  type: string | null | undefined,
): NodeTypeDescriptor | undefined {
  if (!type) return undefined
  return descriptors.find((d) => d.id === type || (d.aliases || []).includes(type))
}

export function descriptorFields(descriptor: NodeTypeDescriptor | undefined) {
  return descriptor?.ui?.fields || []
}
