import type { WfEdge } from './useWorkflowStore';

/**
 * React Flow requires a non-empty, unique id for every edge. Workflows created
 * by older editors (or imported from disk) may omit the id, which prevents the
 * edge from rendering and breaks selection/deletion. Normalize at the store
 * boundary so every load path, undo/redo and programmatic update is covered.
 */
export function normalizeEdgeIds(edges: WfEdge[] | null | undefined): WfEdge[] {
  if (!Array.isArray(edges)) return [];
  const used = new Set<string>();
  return edges.map((edge, index) => {
    const source = typeof edge?.source === 'string' ? edge.source : '';
    const target = typeof edge?.target === 'string' ? edge.target : '';
    const fallback = `e-${source}-${target}-${index + 1}`;
    const current = typeof edge?.id === 'string' ? edge.id.trim() : '';
    const preferred = current || fallback;
    let id = preferred;
    let suffix = 2;
    while (used.has(id)) id = `${preferred}-${suffix++}`;
    used.add(id);
    return id === edge?.id ? edge : { ...edge, id };
  });
}
