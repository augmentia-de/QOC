import { describe, expect, it } from 'vitest';
import { normalizeEdgeIds } from './edgeIds';
import type { WfEdge } from './useWorkflowStore';

function edge(id: string, source: string, target: string): WfEdge {
  return { id, source, target };
}

describe('normalizeEdgeIds', () => {
  it('leaves complete, unique edge ids untouched', () => {
    const edges = [edge('e1', 'start', 'end')];
    const result = normalizeEdgeIds(edges);
    expect(result).toEqual(edges);
    expect(result[0]).toBe(edges[0]);
  });

  it('fills missing and blank ids with deterministic unique values', () => {
    const result = normalizeEdgeIds([
      { source: 'start', target: 'agent' } as WfEdge,
      edge('   ', 'agent', 'end'),
    ]);

    expect(result[0].id).toBe('e-start-agent-1');
    expect(result[1].id).toBe('e-agent-end-2');
    expect(new Set(result.map((e) => e.id)).size).toBe(result.length);
  });

  it('disambiguates duplicate ids', () => {
    const result = normalizeEdgeIds([
      edge('dup', 'start', 'agent'),
      edge('dup', 'agent', 'end'),
    ]);

    expect(result[0].id).toBe('dup');
    expect(result[1].id).toBe('dup-2');
  });

  it('returns an empty list for absent edge collections', () => {
    expect(normalizeEdgeIds(undefined)).toEqual([]);
    expect(normalizeEdgeIds(null)).toEqual([]);
  });
});
