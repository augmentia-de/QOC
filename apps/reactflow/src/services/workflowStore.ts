// Workflow persistence layer.
// Currently backed by localStorage; replace with API calls for DB-backed storage.

const KEY = 'reactflow-workflows';

function readAll() {
  try {
    return JSON.parse(localStorage.getItem(KEY) || '[]');
  } catch {
    return [];
  }
}

function writeAll(list) {
  localStorage.setItem(KEY, JSON.stringify(list));
}

export function listWorkflows() {
  return readAll().map((w) => ({ id: w.id, name: w.name, updatedAt: w.updatedAt }));
}

export function loadWorkflow(id) {
  return readAll().find((w) => w.id === id) || null;
}

export function saveWorkflow(name, nodes, edges, id) {
  const list = readAll();
  const now = new Date().toISOString();
  const resolvedId = id || 'wf-' + Date.now();
  const existingById = list.find((w) => w.id === resolvedId);
  const existingByName = !id ? list.find((w) => w.name === name) : null;
  const existing = existingById || existingByName;
  if (existing) {
    existing.id = resolvedId;
    existing.name = name;
    existing.nodes = nodes;
    existing.edges = edges;
    existing.updatedAt = now;
    writeAll(list);
    return existing.id;
  }
  list.push({ id: resolvedId, name, nodes, edges, createdAt: now, updatedAt: now });
  writeAll(list);
  return resolvedId;
}

export function deleteWorkflow(id) {
  const list = readAll().filter((w) => w.id !== id);
  writeAll(list);
}

export function exportWorkflow(name, nodes, edges) {
  return JSON.stringify({ name, nodes, edges }, null, 2);
}

export function importWorkflow(json) {
  const data = JSON.parse(json);
  return saveWorkflow(data.name || data.id || 'imported', data.nodes || [], data.edges || [], data.id || undefined);
}