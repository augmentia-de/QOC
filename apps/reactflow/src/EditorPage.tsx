import { useState, useCallback, useEffect, useMemo, useRef } from 'react';
import { AgentConfigOverlay } from './components/AgentConfigOverlay.tsx';
import { DecisionConfigOverlay, argsToForm, formToMcpArgs } from './components/DecisionConfigOverlay.tsx';
import { NodeConfigPanel } from './components/NodeConfigPanel.tsx';
import { DecisionBranchesEditor } from './components/DecisionBranchesEditor.tsx';
import { useParams } from 'react-router-dom';
import { useWorkflowStore } from './store/useWorkflowStore.ts';
import {
  ReactFlow,
  MiniMap,
  Controls,
  Background,
  addEdge,
  BackgroundVariant,
} from '@xyflow/react';

import '@xyflow/react/dist/style.css';
import './index.css';
import nodeTypes from './nodeRegistry.ts';
import { DeterministicNode } from './components/workflowNodes.tsx';
import { listNodeTypes, reloadNodeTypes, findDescriptor, type NodeTypeDescriptor } from './services/nodeTypes.ts';
import { useIsMobile } from './hooks/useMediaQuery.ts';
import { SchemaSource } from './components/SchemaSource.tsx';
import NodeListView from './components/NodeListView.tsx';
import { BottomSheet } from './components/BottomSheet.tsx';
import { Toast } from './components/Toast.tsx';
import { ConfirmDialog } from './components/ConfirmDialog.tsx';
import { LabeledEdge } from './components/LabeledEdge.tsx';
import ELK from 'elkjs/lib/elk.bundled.js';
import { listWorkflows, loadWorkflow, saveWorkflow, deleteWorkflow, exportWorkflow, importWorkflow } from './services/workflowStore.ts';
import { listAgents, getAgent, saveAgent, createAgent, seedDummyAgents } from './services/agentStore.ts';
import { agentToForm, formToAgent, type AgentForm } from './services/agentConfig.ts';

const edgeTypes: any = { labeled: LabeledEdge };

// nodeTypes imported from nodeRegistry.js

const NODE_CONTRIBUTORS = [
  {
    id: 'built-in',
    label: 'Built-in Nodes',
    defaultOpen: true,
    color: '#2563eb',
    nodes: [
      { type: 'start', label: 'Start', color: '#5cb85c' },
      { type: 'agent', label: 'Agent', color: '#2563eb' },
      { type: 'context_agent_executor', label: 'Context Agent', color: '#0e7490' },
      { type: 'decision', label: 'Decision', color: '#f0ad4e' },
      { type: 'fork', label: 'Fork', color: '#0891b2' },
      { type: 'join', label: 'Join', color: '#0d9488' },
      { type: 'loop', label: 'Loop', color: '#ea580c' },
      { type: 'hitl', label: 'HITL', color: '#9333ea' },
      { type: 'subworkflow', label: 'Sub-Workflow', color: '#4f46e5' },
      { type: 'compact', label: 'Compact', color: '#059669' },
      { type: 'guard', label: 'Guard', color: '#e11d48' },
      { type: 'inject', label: 'Inject', color: '#65a30d' },
      { type: 'mcp_call', label: 'MCP Call', color: '#c026d3' },
      { type: 'rest_call', label: 'REST Call', color: '#0891b2' },
      { type: 'classify', label: 'Classify', color: '#7c3aed' },
      { type: 'end', label: 'End', color: '#d9534f' },
    ],
  },
  {
    id: 'factory-intake',
    label: 'Factory Intake & Analysis',
    defaultOpen: false,
    color: '#14b8a6',
    nodes: [
      { type: 'node_policy_intake_validator', label: 'Policy Intake Validator', color: '#14b8a6' },
      { type: 'node_spec_completeness_and_slicer', label: 'Spec Completeness & Slicer', color: '#14b8a6' },
      { type: 'node_shared_asset_discovery', label: 'Shared Asset Discovery', color: '#14b8a6' },
    ],
  },
  {
    id: 'factory-scaffold',
    label: 'Factory Scaffold & Transform',
    defaultOpen: false,
    color: '#0d9488',
    nodes: [
      { type: 'node_deterministic_scaffolder', label: 'Deterministic Scaffolder', color: '#0d9488' },
      { type: 'node_openrewrite_executor', label: 'OpenRewrite Executor', color: '#0d9488' },
      { type: 'node_test_integrity_snapshot', label: 'Test Integrity Snapshot', color: '#0d9488' },
    ],
  },
  {
    id: 'factory-patch',
    label: 'Factory Patch',
    defaultOpen: false,
    color: '#059669',
    nodes: [
      { type: 'node_patch_applier', label: 'Patch Applier', color: '#059669' },
    ],
  },
  {
    id: 'factory-gate',
    label: 'Factory Gate (6-Stage)',
    defaultOpen: false,
    color: '#e11d48',
    nodes: [
      { type: 'node_gate_test_integrity', label: 'Gate 1: Test Integrity', color: '#e11d48' },
      { type: 'node_gate_compile_and_unit', label: 'Gate 2: Compile & Unit', color: '#e11d48' },
      { type: 'node_gate_persistence_and_integration', label: 'Gate 3: Persistence & Integration', color: '#e11d48' },
      { type: 'node_gate_contract_compatibility', label: 'Gate 4: Contract Compatibility', color: '#e11d48' },
      { type: 'node_gate_architecture_and_quality', label: 'Gate 5: Architecture & Quality', color: '#e11d48' },
      { type: 'node_gate_security_supply_chain', label: 'Gate 6: Security & Supply Chain', color: '#e11d48' },
    ],
  },
  {
    id: 'factory-governance',
    label: 'Factory Governance & Delivery',
    defaultOpen: false,
    color: '#7c3aed',
    nodes: [
      { type: 'node_policy_risk_classifier', label: 'Policy Risk Classifier', color: '#7c3aed' },
      { type: 'node_audit_logger_and_pr_creator', label: 'Audit Logger & PR Creator', color: '#7c3aed' },
      { type: 'node_telemetry_collector', label: 'Telemetry Collector', color: '#7c3aed' },
    ],
  },
];

const CATEGORY_ORDER = ['built-in', 'integration', 'deterministic', 'other'];
const CATEGORY_LABELS: Record<string, string> = {
  'built-in': 'Built-in Nodes',
  'integration': 'Integration Nodes',
  'deterministic': 'Deterministic Nodes',
  'other': 'Other Nodes',
};
const CATEGORY_COLORS: Record<string, string> = {
  'built-in': '#2563eb',
  'integration': '#0891b2',
  'deterministic': '#0d9488',
  'other': '#6b7280',
};

function paletteFromDescriptors(descriptors: NodeTypeDescriptor[]) {
  const groups = new Map<string, any>();
  for (const d of descriptors) {
    if (!d.id || d.enabled === false) continue;
    const category = d.ui?.category || (d.type === 'built-in' ? 'built-in' : 'deterministic');
    const color = CATEGORY_COLORS[category] || CATEGORY_COLORS.other;
    let group = groups.get(category);
    if (!group) {
      group = {
        id: category,
        label: CATEGORY_LABELS[category] || category,
        defaultOpen: category === 'built-in' || category === 'integration',
        color,
        nodes: [],
      };
      groups.set(category, group);
    }
    group.nodes.push({
      type: d.id,
      label: d.displayName || d.id,
      color,
      deprecated: Boolean(d.deprecated),
    });
  }
  return [...groups.values()].sort((a, b) => {
    const ai = CATEGORY_ORDER.indexOf(a.id);
    const bi = CATEGORY_ORDER.indexOf(b.id);
    return (ai < 0 ? 99 : ai) - (bi < 0 ? 99 : bi);
  });
}


const MOCK_API = 'http://localhost:3001';
const TOOL_OPTIONS = ['Read', 'Write', 'Edit', 'Glob', 'Grep', 'Patch', 'WebFetch', 'Shell'];

function pathKey(nodeId, pathArr) {
  let key = nodeId;
  for (const seg of pathArr) {
    key += typeof seg === 'number' ? '[' + seg + ']' : '.' + seg;
  }
  return key;
}

function hasSelectedBelow(value, path, nodeId, selected) {
  const isObject = value !== null && typeof value === 'object';
  if (!isObject) return false;
  const entries = Array.isArray(value) ? value.map((v, i) => [i, v]) : Object.keys(value).map((k) => [k, value[k]]);
  for (const [k, v] of entries) {
    const childPath = path.concat([k]);
    if (selected.has(pathKey(nodeId, childPath))) return true;
    if (hasSelectedBelow(v, childPath, nodeId, selected)) return true;
  }
  return false;
}

function TreeNode({ value, path, nodeId, selected, onToggle }) {
  const [expanded, setExpanded] = useState(() => hasSelectedBelow(value, path, nodeId, selected));
  const key = pathKey(nodeId, path);
  const checked = selected.has(key);
  const label = path.length ? String(path[path.length - 1]) : 'Kompletter Node';
  const isObject = value !== null && typeof value === 'object';
  const typeLabel = Array.isArray(value) ? 'array[' + value.length + ']' : (value === null ? 'null' : typeof value);
  const childEntries = isObject
    ? (Array.isArray(value) ? value.map((v, i) => [i, v]) : Object.keys(value).map((k) => [k, value[k]]))
    : [];
  return (
    <div style={{ marginLeft: path.length ? 12 : 0, marginTop: 2 }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
        {isObject && childEntries.length > 0 && (
          <span
            onClick={() => setExpanded((e) => !e)}
            style={{ cursor: 'pointer', width: 12, textAlign: 'center', fontSize: 10, color: '#999', userSelect: 'none' }}
          >
            {expanded ? '▼' : '▶'}
          </span>
        )}
        {! (isObject && childEntries.length > 0) && <span style={{ width: 12 }} />}
        <input type="checkbox" checked={checked} onChange={() => onToggle(nodeId, path)} />
        <span
          onClick={() => { if (isObject && childEntries.length > 0) setExpanded((e) => !e); }}
          style={{ cursor: isObject && childEntries.length > 0 ? 'pointer' : 'default', fontWeight: 'bold', fontSize: 11 }}
        >
          {label}
        </span>
        <span style={{ fontSize: 9, color: '#999' }}>({typeLabel})</span>
        {!isObject && <span style={{ fontSize: 9, color: '#aaa' }}>= {String(value)}</span>}
        {checked && isObject && <span style={{ fontSize: 9, color: '#5cb85c' }}>subtree</span>}
      </div>
      {isObject && expanded && childEntries.map(([k, v]) => (
        <TreeNode key={String(k)} value={v} path={path.concat([k])} nodeId={nodeId} selected={selected} onToggle={onToggle} />
      ))}
    </div>
  );
}

let idCounter = 100;
function nextId(type) { return type + '-' + (++idCounter); }

const elk = new ELK();

async function autoLayout(nodes, edges) {
  // Build ELK graph with improved spacing to avoid overlaps.
  const graph = {
    id: 'root',
    layoutOptions: {
      'elk.algorithm': 'layered',
      'elk.direction': 'RIGHT',
      'elk.spacing.nodeNode': '60',
      'elk.layered.spacing.nodeNodeBetweenLayers': '100',
      'elk.layered.spacing.edgeNodeBetweenLayers': '40',
      'elk.layered.crossingMinimization.strategy': 'LAYER_SWEEP',
      'elk.layered.nodePlacement.strategy': 'NETWORK_SIMPLEX',
      'elk.padding': '[top=30,left=30,bottom=30,right=30]',
      'elk.edgeRouting': 'ORTHOGONAL',
      'elk.hierarchyHandling': 'INCLUDE_CHILDREN',
    },
    children: nodes.map((n) => ({
      id: n.id,
      width: 200,
      height: 80,
    })),
    edges: edges.map((e) => ({ id: e.id, sources: [e.source], targets: [e.target] })),
  };
  const layouted = await elk.layout(graph);
  const posMap = new Map((layouted.children || []).map((c) => [c.id, { x: c.x, y: c.y }]));
  return {
    nodes: nodes.map((n) => ({ ...n, position: posMap.get(n.id) || n.position })),
    edges,
  };
}

export default function EditorPage() {
  const isMobile = useIsMobile();
  const { id: routeId } = useParams();
  const nodes = useWorkflowStore((s) => s.nodes);
  const edges = useWorkflowStore((s) => s.edges);
  const selectedId = useWorkflowStore((s) => s.selectedId);
  const selected = selectedId ? nodes.find((n) => n.id === selectedId) || null : null;
  const [nodeTypeDescriptors, setNodeTypeDescriptors] = useState<NodeTypeDescriptor[]>([]);
  const [paletteContributors, setPaletteContributors] = useState<any[]>(NODE_CONTRIBUTORS);
  const [flowNodeTypes, setFlowNodeTypes] = useState<any>(nodeTypes);
  const palette = useMemo(() => paletteContributors.flatMap((c) => c.nodes), [paletteContributors]);
  const selectedNode = (selected as any);
  const selectedDescriptor = useMemo(
    () => findDescriptor(nodeTypeDescriptors, selectedNode?.type),
    [nodeTypeDescriptors, selectedNode?.type],
  );
  const [selectedEdgeId, setSelectedEdgeId] = useState<string | null>(null);
  const selectedEdge = selectedEdgeId ? edges.find((e: any) => e.id === selectedEdgeId) || null : null;
  const setNodes = useWorkflowStore((s) => s.setNodes);
  const setEdges = useWorkflowStore((s) => s.setEdges);
  const setSelected = (n: any) => useWorkflowStore.getState().setSelectedId(n ? n.id : null);
  const onNodesChange = (changes: any) => setNodes((nds: any) => (changes && typeof changes.applyTo === 'function' ? changes.applyTo(nds) : nds));
  const onEdgesChange = (changes: any) => setEdges((eds: any) => (changes && typeof changes.applyTo === 'function' ? changes.applyTo(eds) : eds));
  const [showInputOverlay, setShowInputOverlay] = useState(false);
  const [selectedInputs, setSelectedInputs] = useState(new Set());
  const [showListOverlay, setShowListOverlay] = useState(false);
  const [remoteWorkflows, setRemoteWorkflows] = useState<{ id: string; name: string }[]>([]);
  const [history, setHistory] = useState([]);
  const [historyIndex, setHistoryIndex] = useState(-1);
const [openContributors, setOpenContributors] = useState(() => {
  const init = {};
  for (const c of NODE_CONTRIBUTORS) init[c.id] = c.defaultOpen !== false;
  return init;
});
  useEffect(() => {
    setOpenContributors((prev) => {
      const next = { ...prev };
      for (const contrib of paletteContributors) {
        if (!(contrib.id in next)) next[contrib.id] = contrib.defaultOpen !== false;
      }
      return next;
    });
  }, [paletteContributors]);
  const [showJsonOverlay, setShowJsonOverlay] = useState(false);
  const [showRunOverlay, setShowRunOverlay] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [confirmState, setConfirmState] = useState<{ message: string; onConfirm: () => void } | null>(null);
  const [runInput, setRunInput] = useState('Hello');
  const workflowName = useWorkflowStore((s) => s.workflowName);
  const workflowId = useWorkflowStore((s) => s.workflowId);
  const setWorkflowName = useWorkflowStore((s) => s.setWorkflowName);
  const setWorkflowId = useWorkflowStore((s) => s.setWorkflowId);
  const [agents, setAgents] = useState([]);
  const seededAgentNodeRef = useRef<string | null>(null);
  const [agentRef, setAgentRef] = useState('');
  const [agentEditMode, setAgentEditMode] = useState(false);
  const [agentModel, setAgentModel] = useState('');
  const [agentPrompt, setAgentPrompt] = useState('');
  const [agentJsonOutput, setAgentJsonOutput] = useState(false);
  const [agentSchema, setAgentSchema] = useState('');
  const [showAgentOverlay, setShowAgentOverlay] = useState(false);
  const [showDecisionOverlay, setShowDecisionOverlay] = useState(false);
  const [agentName, setAgentName] = useState('');
  const [agentVersion, setAgentVersion] = useState('1.0.0');
  const [agentCategory, setAgentCategory] = useState('');
  const [agentTemperature, setAgentTemperature] = useState(0.3);
  const [agentMaxTokens, setAgentMaxTokens] = useState(4096);
  const [agentTopP, setAgentTopP] = useState(1.0);
  const [agentActive, setAgentActive] = useState(true);
  const [agentTools, setAgentTools] = useState([]);
  const [agentPermissionRules, setAgentPermissionRules] = useState<any[]>([]);
  const [agentPermissionPreset, setAgentPermissionPreset] = useState('');
  const [agentPermissions, setAgentPermissions] = useState('');
  const [agentGuardrailsInput, setAgentGuardrailsInput] = useState('');
  const [agentGuardrailsOutput, setAgentGuardrailsOutput] = useState('');
  const [agentHooks, setAgentHooks] = useState('');
  const [agentDataPolicyRules, setAgentDataPolicyRules] = useState('');
  const [agentMode, setAgentMode] = useState('all');
  const [agentSkills, setAgentSkills] = useState('');
  const [agentOwnerId, setAgentOwnerId] = useState('');
  const [agentMaxTurns, setAgentMaxTurns] = useState(10);
  const [agentMaxCost, setAgentMaxCost] = useState(1.0);
  const [agentRequiresHITL, setAgentRequiresHITL] = useState(false);
  const [ocText, setOcText] = useState('');

  const agentForm = (): AgentForm => ({
    id: agentRef,
    name: agentName,
    version: agentVersion,
    category: agentCategory,
    model: agentModel,
    temperature: agentTemperature,
    maxTokens: agentMaxTokens,
    topP: agentTopP,
    permissions: agentPermissions,
    prompt: agentPrompt,
    jsonOutput: agentJsonOutput,
    schema: agentSchema,
    tools: agentTools,
    permissionRules: agentPermissionRules,
    permissionPreset: agentPermissionPreset,
    guardrailsInput: agentGuardrailsInput,
    guardrailsOutput: agentGuardrailsOutput,
    hooks: agentHooks,
    dataPolicyRules: agentDataPolicyRules,
    mode: agentMode,
    skills: agentSkills,
    ownerId: agentOwnerId,
    maxTurns: agentMaxTurns,
    maxCost: agentMaxCost,
    active: agentActive,
    requiresHITL: agentRequiresHITL,
  });

  const applyAgentForm = (f: AgentForm) => {
    setAgentRef(f.id);
    setAgentName(f.name);
    setAgentVersion(f.version);
    setAgentCategory(f.category);
    setAgentModel(f.model);
    setAgentTemperature(f.temperature);
    setAgentMaxTokens(f.maxTokens);
    setAgentTopP(f.topP);
    setAgentPermissions(f.permissions);
    setAgentPrompt(f.prompt);
    setAgentJsonOutput(f.jsonOutput);
    setAgentSchema(f.schema);
    setAgentTools(f.tools);
    setAgentPermissionRules(f.permissionRules);
    setAgentPermissionPreset(f.permissionPreset);
    setAgentGuardrailsInput(f.guardrailsInput);
    setAgentGuardrailsOutput(f.guardrailsOutput);
    setAgentHooks(f.hooks);
    setAgentDataPolicyRules(f.dataPolicyRules);
    setAgentMode(f.mode);
    setAgentSkills(f.skills);
    setAgentOwnerId(f.ownerId);
    setAgentMaxTurns(f.maxTurns);
    setAgentMaxCost(f.maxCost);
    setAgentActive(f.active);
    setAgentRequiresHITL(f.requiresHITL);
  };

  useEffect(() => {
    seedDummyAgents();
    // Sync backend agents into localStorage so the editor can resolve
    // agentRef without an async round-trip.
    (async () => {
      try {
        const { Api } = await import('./services/api.ts');
        const res = await Api.agents.list();
        const backendAgents = Array.isArray(res?.agents) ? res.agents : [];
        for (const a of backendAgents) saveAgent(a);
      } catch { /* keep localStorage */ }
      setAgents(listAgents());
    })();
    setAgents(listAgents());
    // Show the workflow picker only when no workflow is selected/loaded yet
    // (e.g. opening the editor directly without a route id). When a workflow
    // is opened via /workflows/:id the overlay must stay closed.
    if (!routeId && useWorkflowStore.getState().nodes.length === 0 && listWorkflows().length > 0) {
      setShowListOverlay(true);
    }
    (async () => {
      try {
        const { Api } = await import('./services/api.ts');
        const res = await Api.agents.list();
        if (Array.isArray(res.agents) && res.agents.length) setAgents(res.agents);
      } catch { /* keep local */ }
    })();
  }, []);

  useEffect(() => {
    if (!routeId) return;
    (async () => {
      try {
        const { Api } = await import('./services/api.ts');
        const wf = await Api.workflows.get(routeId);
        const loadedNodes = wf.nodes || [];
        const loadedEdges = (wf.edges || []).map((e: any) => ({ ...e, type: e.type || 'labeled', data: { ...(e.data || {}), condition: e.condition || e.data?.condition || '' } }));
        setNodes(loadedNodes);
        setEdges(loadedEdges);
        setWorkflowName(wf.name || routeId);
        setWorkflowId(wf.id || routeId);
        pushHistory(loadedNodes, loadedEdges);
      } catch { /* keep */ }
    })();
  }, [routeId]);

  useEffect(() => {
    if (!showListOverlay) return;
    (async () => {
      try {
        const { Api } = await import('./services/api.ts');
        const res = await Api.workflows.list();
        const ids: string[] = res.workflows || [];
        const items = await Promise.all(ids.map(async (id) => {
          try {
            const def = await Api.workflows.get(id);
            return { id, name: def?.name || id };
          } catch {
            return { id, name: id };
          }
        }));
        setRemoteWorkflows(items);
      } catch {
        setRemoteWorkflows([]);
      }
    })();
  }, [showListOverlay]);

  useEffect(() => {
    if (!selectedNode) return;
    setOcText(selectedNode.data?.outputContract ? JSON.stringify(selectedNode.data.outputContract, null, 2) : '');
  }, [selected?.id]);

  useEffect(() => {
    // Mock data is development-only and must never replace a route-loaded
    // workflow or leak into production builds.
    if (routeId || !import.meta.env.DEV) return;
    const currentNodes = useWorkflowStore.getState().nodes;
    if (currentNodes.length > 0) return;
    fetch(MOCK_API + '/nodes')
      .then((r) => r.json())
      .then((data) => setNodes(data))
      .catch(() => {
        setNodes([
          { id: 'start-1', type: 'start', position: { x: 50, y: 100 }, data: { title: 'Start', structure: '{\n  "input": "any"\n}' } },
          { id: 'agent-1', type: 'agent', position: { x: 200, y: 50 }, data: { title: 'Code Reviewer', agentRef: 'code-reviewer', model: 'gpt-4o-mini', systemPrompt: 'Review the provided code and return issues.', jsonOutput: true, responseSchema: { type: 'object', properties: { summary: { type: 'string' }, issues: { type: 'array' } } } } },
          { id: 'decision-1', type: 'decision', position: { x: 400, y: 50 }, data: { title: 'Severity Check', condition: "input.severity === 'critical'" } },
          { id: 'rest-1', type: 'rest_call', position: { x: 600, y: 50 }, data: { title: 'HTTP Request', args: { method: 'GET', url: 'https://api.example.com/data' } } },
          { id: 'end-1', type: 'end', position: { x: 800, y: 100 }, data: { title: 'End' } },
        ]);
      });
    fetch(MOCK_API + '/edges')
      .then((r) => r.json())
      .then((data) => setEdges((data || []).map((e) => ({ ...e, type: e.type || 'labeled' }))))
      .catch(() => {
        setEdges([
          { id: 'e1-2', source: 'start-1', target: 'agent-1', type: 'labeled' },
          { id: 'e2-3', source: 'agent-1', target: 'decision-1', type: 'labeled' },
          { id: 'e3-4', source: 'decision-1', target: 'rest-1', type: 'labeled' },
          { id: 'e4-5', source: 'rest-1', target: 'end-1', type: 'labeled' },
        ]);
      });
  }, [routeId, setNodes, setEdges]);

  const onConnect = useCallback(
    (params) => setEdges((eds) => {
      const next = addEdge({ ...params, type: 'labeled', data: { condition: '' } }, eds);
      pushHistory(nodes, next);
      return next;
    }),
    [setEdges, nodes]
  );

  const onNodeClick = useCallback((event, node) => { setSelectedEdgeId(null); setSelected(node); }, []);

  const addNode = (type) => {
    const id = nextId(type);
    const newNode = {
      id: id,
      type: type,
      position: { x: 250, y: 150 },
      data: { title: type.charAt(0).toUpperCase() + type.slice(1), label: type.charAt(0).toUpperCase() + type.slice(1) },
    };
    setNodes((nds) => {
      const next = nds.concat([newNode]);
      pushHistory(next, edges);
      return next;
    });
    setSelected(newNode);
  };

  const updateSelected = (key, value) => {
    if (!selected) return;
    setNodes((nds) =>
      nds.map((n) =>
        n.id === selected.id ? { ...n, data: { ...n.data, [key]: value } } : n
      )
    );
  };

  // selectedNode defined above as any

  const pushHistory = (n, e) => {
    setHistory((prev) => {
      const next = prev.slice(0, historyIndex + 1);
      next.push({ nodes: JSON.parse(JSON.stringify(n)), edges: JSON.parse(JSON.stringify(e)) });
      return next;
    });
    setHistoryIndex((i) => i + 1);
  };

  const undo = () => {
    if (historyIndex <= 0) return;
    const prev = history[historyIndex - 1];
    setNodes(prev.nodes);
    setEdges(prev.edges.map((ed) => ({ ...ed, type: ed.type || 'labeled' })));
    setHistoryIndex((i) => i - 1);
  };

  const redo = () => {
    if (historyIndex >= history.length - 1) return;
    const next = history[historyIndex + 1];
    setNodes(next.nodes);
    setEdges(next.edges.map((ed) => ({ ...ed, type: ed.type || 'labeled' })));
    setHistoryIndex((i) => i + 1);
  };

  useEffect(() => {
    if (!selectedNode || selectedNode.type !== 'agent') return;
    // Re-seed only when a different node is selected. The agent catalogue can
    // refresh asynchronously (Api.agents.list); re-running the effect then
    // would discard edits the user already made in the open dialog.
    if (seededAgentNodeRef.current === selectedNode.id) return;
    seededAgentNodeRef.current = selectedNode.id;
    const d = (selectedNode.data || {}) as any;
    setAgentRef(d.agentRef || '');
    // Prefer workflow-stored (custom) values; fall back to ref only for missing fields.
    setAgentModel(d.model || '');
    setAgentPrompt(d.systemPrompt || '');
    setAgentJsonOutput(Boolean(d.jsonOutput));
    setAgentSchema(d.responseSchema ? JSON.stringify(d.responseSchema, null, 2) : (d.structure || ''));
    setAgentName(d.agentName || d.title || '');
    setAgentVersion(d.agentVersion || '1.0.0');
    setAgentCategory(d.agentCategory || '');
    setAgentTemperature(typeof d.temperature === 'number' ? d.temperature : 0.3);
    setAgentMaxTokens(typeof d.maxTokens === 'number' ? d.maxTokens : 4096);
    setAgentTopP(typeof d.topP === 'number' ? d.topP : 1.0);
    setAgentActive(d.active !== false);
    setAgentTools(Array.isArray(d.tools) ? d.tools : []);
    setAgentPermissionRules(Array.isArray(d.permissionRules) ? d.permissionRules : []);
    setAgentPermissionPreset(typeof d.permissionPreset === 'string' ? d.permissionPreset : '');
    setAgentPermissions(Array.isArray(d.rolesAllowed) ? d.rolesAllowed.join(', ') : (d.permissions || ''));
    setAgentGuardrailsInput(Array.isArray(d.guardrailsInput) ? d.guardrailsInput.join(', ') : '');
    setAgentGuardrailsOutput(Array.isArray(d.guardrailsOutput) ? d.guardrailsOutput.join(', ') : '');
    setAgentHooks(Array.isArray(d.hooks) ? d.hooks.join(', ') : '');
    setAgentDataPolicyRules(typeof d.dataPolicyRules === 'string' ? d.dataPolicyRules : '');
    setAgentMode(d.mode || 'all');
    setAgentSkills(Array.isArray(d.skills) ? d.skills.join(', ') : '');
    setAgentOwnerId(d.ownerId || '');
    setAgentMaxTurns(typeof d.maxTurns === 'number' ? d.maxTurns : 10);
    setAgentMaxCost(typeof d.maxCost === 'number' ? d.maxCost : 1.0);
    setAgentRequiresHITL(Boolean(d.requiresHumanApproval));
    setAgentEditMode(false);
    const ref = d.agentRef;
    if (ref) {
      const a = getAgent(ref);
      if (a) {
        // only fill gaps from ref
        if (!d.model) setAgentModel(a.model || '');
        if (!d.systemPrompt) setAgentPrompt(a.systemPrompt || '');
        if (d.jsonOutput === undefined) setAgentJsonOutput(Boolean(a.jsonOutput));
        if (!d.responseSchema) setAgentSchema(a.responseSchema ? JSON.stringify(a.responseSchema, null, 2) : '');
        if (!d.agentName && !d.title) setAgentName(a.name || '');
        if (!d.agentVersion) setAgentVersion(a.version || '1.0.0');
        if (!d.agentCategory) setAgentCategory(a.category || '');
        if (typeof d.temperature !== 'number') setAgentTemperature(typeof a.temperature === 'number' ? a.temperature : 0.3);
        if (typeof d.maxTokens !== 'number') setAgentMaxTokens(typeof a.maxTokens === 'number' ? a.maxTokens : 4096);
        if (typeof d.topP !== 'number') setAgentTopP(typeof a.topP === 'number' ? a.topP : 1.0);
        if (d.active === undefined) setAgentActive(a.active !== false);
        if (!Array.isArray(d.tools) || d.tools.length === 0) setAgentTools(Array.isArray(a.tools) ? a.tools : []);
        if (!Array.isArray(d.permissionRules)) setAgentPermissionRules(Array.isArray(a.permissions) ? a.permissions : []);
        if (typeof d.permissionPreset !== 'string') setAgentPermissionPreset('');
        if (!d.rolesAllowed && !d.permissions) setAgentPermissions(Array.isArray(a.rolesAllowed) ? a.rolesAllowed.join(', ') : (a.permissions || ''));
        if (!Array.isArray(d.guardrailsInput)) setAgentGuardrailsInput(Array.isArray(a.guardrailsInput) ? a.guardrailsInput.join(', ') : '');
        if (!Array.isArray(d.guardrailsOutput)) setAgentGuardrailsOutput(Array.isArray(a.guardrailsOutput) ? a.guardrailsOutput.join(', ') : '');
        if (!Array.isArray(d.hooks)) setAgentHooks(Array.isArray(a.hooks) ? a.hooks.join(', ') : '');
        if (!d.dataPolicyRules) setAgentDataPolicyRules(typeof a.dataPolicyRules === 'string' ? a.dataPolicyRules : '');
        if (!d.mode) setAgentMode(a.mode || 'all');
        if (!Array.isArray(d.skills)) setAgentSkills(Array.isArray(a.skills) ? a.skills.join(', ') : '');
        if (!d.ownerId) setAgentOwnerId(a.ownerId || '');
        if (typeof d.maxTurns !== 'number') setAgentMaxTurns(typeof a.maxTurns === 'number' ? a.maxTurns : 10);
        if (typeof d.maxCost !== 'number') setAgentMaxCost(typeof a.maxCost === 'number' ? a.maxCost : 1.0);
        if (d.requiresHumanApproval === undefined) setAgentRequiresHITL(Boolean(a.requiresHITL ?? a.requiresHumanApproval));
      }
    }
  }, [selected?.id, selectedNode?.type, agents]);

  function getPredecessors(nodeId) {
    // Only direct predecessors (nodes with an edge into nodeId).
    const direct = new Set();
    edges
      .filter((e) => e.target === nodeId)
      .forEach((e) => {
        if (e.source && e.source !== nodeId) direct.add(e.source);
      });
    return [...direct].map((id) => nodes.find((n) => n.id === id)).filter(Boolean);
  }

  const predecessors = useMemo(
    () => (selected ? getPredecessors(selected.id) : []),
    [selected, nodes, edges]
  );

  const resolveOutputTree = (node) => {
    const visited = new Set();
    const walk = (n) => {
      if (!n || visited.has(n.id)) return (n && n.data) || {};
      visited.add(n.id);
      const d = (n.data || {}) as any;
      const contract = d.outputContract || d.responseSchema;
      if (contract && typeof contract === 'object' && contract.properties && typeof contract.properties === 'object') {
        return contract.properties;
      }
      // Pass-through nodes: inherit from direct predecessors.
      const preds = edges.filter((e) => e.target === n.id).map((e) => nodes.find((x) => x.id === e.source)).filter(Boolean);
      for (const p of preds) {
        const t = walk(p);
        if (t && typeof t === 'object' && Object.keys(t).length > 0) return t;
      }
      return {};
    };
    return walk(node);
  };

  function pathKey(nodeId, pathArr) {
    let key = nodeId;
    for (const seg of pathArr) {
      key += typeof seg === 'number' ? '[' + seg + ']' : '.' + seg;
    }
    return key;
  }

  const toggleInput = (nodeId, pathArr) => {
    const key = pathKey(nodeId, pathArr);
    setSelectedInputs((prev) => {
      const next = new Set(prev);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  };

  function collectSelected(node, pathArr, value, selectedSet, out) {
    const key = pathKey(node.id, pathArr);
    if (selectedSet.has(key)) {
      out.push({ nodeId: node.id, type: node.type, path: key, value: value });
      return; // selected subtree covers children
    }
    if (Array.isArray(value)) {
      value.forEach((v, i) => collectSelected(node, pathArr.concat([i]), v, selectedSet, out));
    } else if (value !== null && typeof value === 'object') {
      Object.keys(value).forEach((k) => collectSelected(node, pathArr.concat([k]), value[k], selectedSet, out));
    }
  }

  const applyInputs = () => {
    if (!selected) return;
    let effective = selectedInputs;
    if (!effective || effective.size === 0) {
      effective = new Set(predecessors.map((p) => {
        const d = p.data || {};
        if (d.lastMessage !== undefined) return p.id + '.lastMessage';
        if (d.lastResult !== undefined) return p.id + '.lastResult';
        return p.id;
      }));
    }
    const chosen = [];
    predecessors.forEach((p) => {
      const treeValue = resolveOutputTree(p);
      collectSelected(p, [], treeValue, effective, chosen);
    });
    updateSelected('inputs', chosen);
    // Bridge: input-source selections become runtime contextRefs (single source of truth).
    updateSelected('contextRefs', chosen.map((c: any) => c.path || c.nodeId));
    setShowInputOverlay(false);
  };

  const openInputOverlay = () => {
    const current = (selectedNode && selectedNode.data && selectedNode.data.inputs) || [];
    const refs = (selectedNode && selectedNode.data && selectedNode.data.contextRefs) || [];
    // Fall back to contextRefs when inputs (UI-only) is not persisted by the backend.
    const seed = current.length > 0
      ? current.map((i) => i.path || i.nodeId)
      : refs;
    setSelectedInputs(new Set(seed));
    setShowInputOverlay(true);
  };

  const openAgentOverlay = () => {
    setShowAgentOverlay(true);
  };

  const saveAgentOverlayToNode = () => {
    const schema = agentSchema.trim() ? (() => { try { return JSON.parse(agentSchema); } catch { return null; } })() : null;
    updateSelected('title', agentName || selectedNode?.data?.title);
    updateSelected('label', agentName || selectedNode?.data?.title);
    updateSelected('agentName', agentName);
    updateSelected('agentVersion', agentVersion);
    updateSelected('agentCategory', agentCategory);
    updateSelected('model', agentModel);
    updateSelected('systemPrompt', agentPrompt);
    updateSelected('jsonOutput', agentJsonOutput);
    updateSelected('responseSchema', schema);
    updateSelected('temperature', agentTemperature);
    updateSelected('maxTokens', agentMaxTokens);
    updateSelected('topP', agentTopP);
    updateSelected('active', agentActive);
    updateSelected('tools', agentTools);
    updateSelected('permissionRules', agentPermissionRules);
    updateSelected('permissionPreset', agentPermissionPreset);
    updateSelected('permissions', agentPermissions);
    updateSelected('rolesAllowed', (agentPermissions.split(',').map((s) => s.trim()).filter(Boolean).length
      ? agentPermissions.split(',').map((s) => s.trim()).filter(Boolean)
      : ['*']));
    updateSelected('guardrailsInput', agentGuardrailsInput.split(',').map((s) => s.trim()).filter(Boolean));
    updateSelected('guardrailsOutput', agentGuardrailsOutput.split(',').map((s) => s.trim()).filter(Boolean));
    updateSelected('hooks', agentHooks.split(',').map((s) => s.trim()).filter(Boolean));
    updateSelected('dataPolicyRules', agentDataPolicyRules);
    updateSelected('mode', agentMode);
    updateSelected('skills', agentSkills.split(',').map((s) => s.trim()).filter(Boolean));
    updateSelected('ownerId', agentOwnerId);
    updateSelected('maxTurns', agentMaxTurns);
    updateSelected('maxCost', agentMaxCost);
    updateSelected('requiresHumanApproval', agentRequiresHITL);
    updateSelected('customized', true);
  };

  const saveAgentOverlayRef = async () => {
    const id = agentRef || ('agent-' + Date.now());
    const agent = formToAgent({ ...agentForm(), id, name: agentName || id });
    if (!agentRef) {
      const created = createAgent(agent);
      setAgentRef(created.id);
      updateSelected('agentRef', created.id);
    } else {
      saveAgent(agent);
    }
    setAgents(listAgents());
    try {
      const { Api } = await import('./services/api.ts');
      if (agentRef) await Api.agents.save(agentRef, agent); else { const c = await Api.agents.create(agent); setAgentRef(c.id); updateSelected('agentRef', c.id); }
    } catch { /* keep local */ }
  };

  const handleSaveAgentRefToFile = async () => {
    const id = agentRef || ('agent-' + Date.now());
    const agent = formToAgent({ ...agentForm(), id, name: agentName || id });
    const targetId = agent.id;
    try {
      const { Api } = await import('./services/api.ts');
      if (agentRef) await Api.agents.save(id, agent); else { const c = await Api.agents.create(agent); setAgentRef(c.id); updateSelected('agentRef', c.id); }
      showToast('Gespeichert in data/agents/' + id + '.json');
      return;
    } catch {
      const blob = new Blob([JSON.stringify(agent, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = id + '.json';
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    }
  };

  const resetAgentOverlayToRef = async () => {
    let a = getAgent(agentRef);
    if (!a) {
      // Fall back to backend API (DB) when not in localStorage
      try {
        const { QocApi } = await import('./services/qocApi.ts');
        const res = await QocApi.agents.get(agentRef);
        if (res) {
          a = res;
          saveAgent(res);
        }
      } catch { /* keep */ }
    }
    if (!a) return;
    updateSelected('customized', false);
    const form = agentToForm(a);
    applyAgentForm({ ...form, id: agentRef });
  };

  const showToast = useCallback((msg: string) => setToast(msg), []);

  const refreshNodeTypes = useCallback(async () => {
    try {
      const descriptors = await listNodeTypes();
      if (!descriptors.length) return;
      setNodeTypeDescriptors(descriptors);
      setPaletteContributors(paletteFromDescriptors(descriptors));
      setFlowNodeTypes((prev) => {
        const next = { ...prev };
        for (const d of descriptors) {
          if (d.enabled !== false && !next[d.id]) next[d.id] = DeterministicNode;
        }
        return next;
      });
    } catch {
      // The editor remains usable with the built-in fallback palette when
      // the workflow API is not reachable (e.g. static preview).
    }
  }, []);

  useEffect(() => {
    refreshNodeTypes();
  }, [refreshNodeTypes]);

  const handleReloadNodeTypes = useCallback(async () => {
    try {
      const result = await reloadNodeTypes('strict');
      await refreshNodeTypes();
      showToast('Node types reloaded: ' + (result?.nodeTypes ?? 0) + ' types'
        + (result?.warnings?.length ? ' (' + result.warnings.length + ' warnings)' : ''));
    } catch (e: any) {
      showToast('Node type reload failed: ' + (e?.message || e));
    }
  }, [refreshNodeTypes, showToast]);
  const requestConfirm = useCallback((message: string, onConfirm: () => void) => {
    setConfirmState({ message, onConfirm });
  }, []);

  const handleNew = useCallback(() => {
    const start = { id: 'start-1', type: 'start', position: { x: 50, y: 100 }, data: { title: 'Start' } };
    const end = { id: 'end-1', type: 'end', position: { x: 300, y: 100 }, data: { title: 'Ende' } };
    const edge = { id: 'e-start-end', source: 'start-1', target: 'end-1', type: 'labeled' };
    setNodes([start, end]);
    setEdges([edge]);
    setWorkflowName('untitled');
    setWorkflowId('untitled');
    pushHistory([start, end], [edge]);
  }, [setNodes, setEdges, setWorkflowName, pushHistory]);

  const handleSave = async () => {
    const name = workflowName.trim() || 'untitled';
    const id = (workflowId || name).trim() || name;
    try {
      const { Api } = await import('./services/api.ts');
      await Api.workflows.save(id, { id, name, version: '1.0.0', status: 'draft', nodes, edges, agents: [], ownerId: '', systemPrompt: '', inputSchema: null });
      setWorkflowId(id);
      showToast('Gespeichert');
    } catch {
      saveWorkflow(name, nodes, edges, id);
      setWorkflowId(id);
      showToast('Speichern fehlgeschlagen – lokal gespeichert');
    }
  };

  const handleSaveToFile = async () => {
    const name = workflowName.trim() || 'untitled';
    const id = (workflowId || name).trim() || name;
    const def = { id, name, version: '1.0.0', status: 'draft', nodes, edges, agents: [], ownerId: '', systemPrompt: '', inputSchema: null };
    try {
      const { Api } = await import('./services/api.ts');
      await Api.workflows.save(id, def);
      setWorkflowId(id);
      showToast('Gespeichert in data/workflows/' + id + '.json');
      return;
    } catch {
      // Fallback: Download
      const json = exportWorkflow ? exportWorkflow(name, nodes, edges) : JSON.stringify(def, null, 2);
      const blob = new Blob([json], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = name.replace(/[^a-z0-9-_]/gi, '_') + '.json';
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    }
  };

  const handleLoadFromFile = (event) => {
    const file = event.target.files && event.target.files[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      try {
        const raw = typeof reader.result === 'string' ? reader.result : '';
        const parsed = raw ? JSON.parse(raw) : {};
        // An imported file keeps its explicit id. Without one the editor stays
        // "unsaved": the backend save falls back to the workflow name instead
        // of an arbitrary generated id.
        const explicitId = parsed && typeof parsed.id === 'string' ? parsed.id : '';
        const id = importWorkflow(raw);
        const wf = loadWorkflow(id);
        if (wf) {
          setNodes(wf.nodes || []);
          setEdges((wf.edges || []).map((e: any) => ({ ...e, type: e.type || 'labeled', data: { ...(e.data || {}), condition: e.condition || e.data?.condition || '' } })));
          setWorkflowName(wf.name || '');
          setWorkflowId(explicitId);
        }
        setShowListOverlay(false);
      } catch (e) {
        showToast('Import fehlgeschlagen: ' + (e && e.message ? e.message : e));
      }
    };
    reader.readAsText(file);
    event.target.value = '';
  };

  const handleLoad = async (id) => {
    try {
      const { Api } = await import('./services/api.ts');
      const wf = await Api.workflows.get(id);
      setNodes(wf.nodes || []);
      setEdges((wf.edges || []).map((e) => ({ ...e, type: e.type || 'labeled' })));
      setWorkflowName(wf.name || id);
      setWorkflowId(wf.id || id);
      setShowListOverlay(false);
      return;
    } catch { /* fallback */ }
    const wf = loadWorkflow(id);
    if (wf) {
      setNodes(wf.nodes || []);
      setEdges(wf.edges || []);
      setShowListOverlay(false);
    }
  };

  const handleDelete = (id) => {
    requestConfirm('Delete this workflow?', async () => {
      try {
        const { Api } = await import('./services/api.ts');
        await Api.workflows.delete(id);
      } catch { deleteWorkflow(id); }
      setRemoteWorkflows((prev) => prev.filter((x) => x.id !== id));
      setShowListOverlay(false);
      setConfirmState(null);
    });
  };

  const handleValidate = async () => {
    const def = { id: (workflowId || workflowName).trim() || 'untitled', name: workflowName.trim() || 'untitled', nodes, edges };
    try {
      const { QocApi } = await import('./services/qocApi.ts');
      const res = await QocApi.workflows.validate(def);
      if (res.valid) showToast('Workflow is valid! ' + (res.summary || ''));
      else showToast('Validation errors:\n' + (res.errors || []).join('\n'));
      return;
    } catch { /* fallback */ }
    const errors = [];
    if (nodes.length === 0) errors.push('No nodes');
    const ids = new Set(nodes.map((n) => n.id));
    edges.forEach((e) => {
      if (!ids.has(e.source)) errors.push('Edge ' + e.id + ': unknown source ' + e.source);
      if (!ids.has(e.target)) errors.push('Edge ' + e.id + ': unknown target ' + e.target);
    });
    const hasStart = nodes.some((n) => n.type === 'start');
    const hasEnd = nodes.some((n) => n.type === 'end');
    if (!hasStart) errors.push('Missing start node');
    if (!hasEnd) errors.push('Missing end node');
    if (errors.length) showToast('Validation errors:\n' + errors.join('\n'));
    else showToast('Workflow is valid!');
  };

  const runWorkflow = async () => {
    const errors = [];
    if (nodes.length === 0) errors.push('No nodes');
    const hasStart = nodes.some((n) => n.type === 'start');
    if (!hasStart) errors.push('Missing start node');
    if (errors.length) { showToast('Cannot run:\n' + errors.join('\n')); return; }
    const def = { id: (workflowId || workflowName).trim() || 'untitled', name: workflowName.trim() || 'untitled', nodes, edges };
    // Close the dialog before the synchronous run endpoint answers: a long
    // workflow must not keep the editor blocked. The run stays observable on
    // /runs; the toast reports the result when it arrives.
    setShowRunOverlay(false);
    try {
      const { QocApi } = await import('./services/qocApi.ts');
      const res = await QocApi.workflows.run(def, runInput);
      showToast('Ergebnis: ' + (res.result || 'OK') + '\nOrder: ' + (res.order || []).join(', '));
    } catch (e) {
      showToast('Run fehlgeschlagen: ' + (e instanceof Error ? e.message : String(e)));
    }
  };

  const handleAutoLayout = async () => {
    if (nodes.length === 0) return;
    try {
      const result = await autoLayout(nodes, edges);
      setNodes(result.nodes);
      setEdges(result.edges.map((e) => ({ ...e, type: e.type || 'labeled' })));
      pushHistory(result.nodes, result.edges);
    } catch (e) {
      console.error('Auto-layout failed', e);
      showToast('Auto-Layout fehlgeschlagen: ' + (e && e.message ? e.message : e));
    }
  };

  // Overlays shared by both layouts: run, list and the JSON export. They are
  // plain fixed-position dialogs, so the mobile editor gets the same actions.
  const sharedOverlays = (
    <>
      {showJsonOverlay && (
        <div style={{ position: 'fixed', top: 0, left: 0, right: 0, bottom: 0, background: 'rgba(0,0,0,0.7)', display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 1000 }}>
          <div style={{ background: '#2d2d2d', padding: 16, borderRadius: 8, width: 'min(640px, 92vw)', maxHeight: '80vh', overflow: 'auto', color: '#d4d4d4', fontSize: 12 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
              <h3 style={{ margin: 0 }}>Workflow (JSON)</h3>
              <button onClick={() => setShowJsonOverlay(false)} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer', fontSize: 16 }}>x</button>
            </div>
            <textarea readOnly value={JSON.stringify({ id: (workflowId || workflowName).trim() || 'untitled', name: workflowName.trim() || 'untitled', version: '1.0.0', status: 'draft', nodes, edges, agents: [], ownerId: '', systemPrompt: '', inputSchema: null }, null, 2)} style={{ width: '100%', height: '60vh', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555', fontFamily: 'monospace', fontSize: 11, resize: 'none' }} />
          </div>
        </div>
      )}

      {showRunOverlay && (
        <div data-testid="run-overlay" style={{ position: 'fixed', top: 0, left: 0, right: 0, bottom: 0, background: 'rgba(0,0,0,0.7)', display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 1000 }}>
          <div style={{ background: '#2d2d2d', padding: 16, borderRadius: 8, width: 'min(520px, 92vw)', maxHeight: '80vh', overflow: 'auto', color: '#d4d4d4', fontSize: 12 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
              <h3 style={{ margin: 0 }}>Run workflow – initial input</h3>
              <button onClick={() => setShowRunOverlay(false)} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer', fontSize: 16 }}>x</button>
            </div>
            <p style={{ fontSize: 11, color: '#999', margin: '0 0 8px' }}>Provide the initial data for this run. Prefilled with an example; use JSON when a structure is defined.</p>
            <textarea value={runInput} onChange={(e) => setRunInput(e.target.value)} style={{ width: '100%', height: 140, background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #555', fontFamily: 'monospace', fontSize: 11, resize: 'vertical' }} />
            <div style={{ marginTop: 8, display: 'flex', gap: 8 }}>
              <button onClick={runWorkflow} style={{ background: '#d9534f', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, cursor: 'pointer' }}>Run</button>
              <button onClick={() => setShowRunOverlay(false)} style={{ background: '#555', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, cursor: 'pointer' }}>Cancel</button>
            </div>
          </div>
        </div>
      )}

      {showListOverlay && (
        <div data-testid="list-overlay" style={{ position: 'fixed', top: 0, left: 0, right: 0, bottom: 0, background: 'rgba(0,0,0,0.7)', display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 1000 }}>
          <div style={{ background: '#2d2d2d', padding: 16, borderRadius: 8, width: 'min(400px, 92vw)', maxHeight: '80vh', overflow: 'auto', color: '#d4d4d4', fontSize: 12 }}>
            <h3 style={{ margin: '0 0 8px' }}>Workflows</h3>
            {listWorkflows().length === 0 && remoteWorkflows.length === 0 && <p style={{ color: '#999' }}>No saved workflows.</p>}
            {[...new Map<string, string>([
              ...remoteWorkflows.map((w): [string, string] => [w.id, w.name]),
              ...listWorkflows().map((w): [string, string] => [w.id, w.name || w.id]),
            ]).entries()].map(([id, name]) => (
              <div key={id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: 6, border: '1px solid #555', borderRadius: 4, marginBottom: 6 }}>
                <span title={id}>{name}</span>
                <div>
                  <button onClick={() => handleLoad(id)} style={{ background: '#337ab7', color: '#fff', border: 'none', padding: '2px 8px', borderRadius: 4, marginRight: 4, fontSize: 11 }}>Load</button>
                  <button onClick={() => handleDelete(id)} style={{ background: '#d9534f', color: '#fff', border: 'none', padding: '2px 8px', borderRadius: 4, fontSize: 11 }}>Delete</button>
                </div>
              </div>
            ))}
            <div style={{ marginTop: 8 }}>
              <label style={{ fontSize: 11, color: '#999' }}>Import from file: <input type="file" accept=".json" onChange={handleLoadFromFile} style={{ fontSize: 11 }} /></label>
            </div>
            <div style={{ marginTop: 8, display: 'flex', gap: 8 }}>
              <button onClick={handleNew} style={{ background: '#5cb85c', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4 }}>New (Start+End)</button>
              <button onClick={() => setShowListOverlay(false)} style={{ background: '#555', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4 }}>Close</button>
            </div>
          </div>
        </div>
      )}
    </>
  );

  const mobileBtn = (bg: string, disabled = false) => ({
    flex: '0 0 auto' as const, padding: '4px 10px', background: disabled ? '#333' : bg,
    color: disabled ? '#777' : '#fff', border: 'none', borderRadius: 4,
    cursor: disabled ? ('not-allowed' as const) : ('pointer' as const), fontSize: 12,
    opacity: disabled ? 0.6 : 1,
  });

  if (isMobile) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', width: '100%', height: '100%' }}>
        <div style={{ padding: 8, background: '#161616', color: '#d4d4d4', borderBottom: '1px solid #333' }}>
          <input data-testid="workflow-name" aria-label="Workflow-Name" value={workflowName} onChange={(e) => setWorkflowName(e.target.value)} placeholder="Workflow name" style={{ background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, padding: '4px 8px', fontSize: 12, width: '100%' }} />
        </div>
        {/* The mobile editor is not a viewer: save, validate and run stay available. */}
        <div style={{ display: 'flex', gap: 4, padding: 6, background: '#161616', overflowX: 'auto', borderBottom: '1px solid #333' }}>
          <button data-testid="toolbar-new" onClick={handleNew} style={mobileBtn('#5cb85c')}>Neu</button>
          <button data-testid="toolbar-save" onClick={handleSave} style={mobileBtn('#5cb85c')}>Speichern</button>
          <button data-testid="toolbar-undo" onClick={undo} disabled={historyIndex <= 0} style={mobileBtn('#6c757d', historyIndex <= 0)}>Undo</button>
          <button data-testid="toolbar-redo" onClick={redo} disabled={historyIndex >= history.length - 1} style={mobileBtn('#6c757d', historyIndex >= history.length - 1)}>Redo</button>
          <button data-testid="toolbar-validate" onClick={handleValidate} style={mobileBtn('#f0ad4e')}>Prüfen</button>
          <button data-testid="toolbar-run" onClick={() => { setRunInput('Hello'); setShowRunOverlay(true) }} style={mobileBtn('#d9534f')}>Run</button>
          <button data-testid="toolbar-list" onClick={() => setShowListOverlay(true)} style={mobileBtn('#337ab7')}>Liste</button>
        </div>
        <div style={{ display: 'flex', gap: 4, padding: 6, background: '#161616', overflowX: 'auto', borderBottom: '1px solid #333' }}>
          {palette.map((n) => (
            <button
              key={n.type}
              data-testid={'palette-' + n.type}
              aria-label={n.label}
              onClick={() => addNode(n.type)}
              style={{ flex: '0 0 auto', padding: '4px 8px', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid ' + n.color, borderRadius: 4, cursor: 'pointer', fontSize: 11 }}
            >
              {n.label}
            </button>
          ))}
        </div>
        <div style={{ flex: 1, minHeight: 0, display: 'flex' }}>
          <div style={{ width: 200, borderRight: '1px solid #333', overflow: 'auto' }}>
            <NodeListView nodes={nodes} selectedId={selected?.id} onSelect={(id) => setSelected(nodes.find((n) => n.id === id) || null)} onAddNode={() => addNode('agent')} onDeleteNode={(id) => setNodes((nds) => nds.filter((n) => n.id !== id))} />
          </div>
          <div data-testid="workflow-canvas" style={{ flex: 1 }}>
            <ReactFlow nodes={nodes} edges={edges} onNodesChange={onNodesChange} onEdgesChange={onEdgesChange} onConnect={onConnect} onNodeClick={onNodeClick} nodeTypes={flowNodeTypes} edgeTypes={edgeTypes} defaultEdgeOptions={{ type: 'labeled' }} deleteKeyCode={['Backspace', 'Delete']} fitView>
              <Controls />
              <Background variant={BackgroundVariant.Dots} gap={12} size={1} />
            </ReactFlow>
          </div>
        </div>
        <BottomSheet open={!!selectedNode} onClose={() => setSelected(null)} title={selectedNode?.id}>
          {selectedNode && (
            <div style={{ fontSize: 12 }}>
              {/* reuse minimal props */}
              <div>Label: {selectedNode.data?.label || selectedNode.data?.title}</div>
            </div>
          )}
        </BottomSheet>
        {sharedOverlays}
        <Toast message={toast} onClose={() => setToast(null)} />
        <ConfirmDialog
          message={confirmState?.message ?? null}
          onConfirm={() => { confirmState?.onConfirm(); setConfirmState(null); }}
          onCancel={() => setConfirmState(null)}
        />
      </div>
    );
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', width: '100%', height: '100%' }}>
      <div style={{ display: 'flex', gap: 8, padding: 8, background: '#161616', color: '#d4d4d4', borderBottom: '1px solid #333', alignItems: 'center', flexWrap: 'wrap' }}>
        <span style={{ fontWeight: 'bold', color: '#5bc0de' }}>Workflow Editor</span>
        <input data-testid="workflow-name" aria-label="Workflow-Name" value={workflowName} onChange={(e) => setWorkflowName(e.target.value)} placeholder="Workflow name" style={{ background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, padding: '4px 8px', fontSize: 12 }} />
        <button data-testid="toolbar-new" aria-label="New (Start+End)" onClick={handleNew} style={{ background: '#5cb85c', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>New (Start+End)</button>
        <button data-testid="toolbar-save" aria-label="Save" onClick={handleSave} style={{ background: '#5cb85c', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Save</button>
        <button data-testid="toolbar-save-file" aria-label="Save to file" onClick={handleSaveToFile} style={{ background: '#17a2b8', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Save to file</button>
        <button data-testid="toolbar-undo" aria-label="Undo" onClick={undo} disabled={historyIndex <= 0} style={{ background: '#6c757d', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12, opacity: historyIndex <= 0 ? 0.5 : 1 }}>Undo</button>
        <button data-testid="toolbar-redo" aria-label="Redo" onClick={redo} disabled={historyIndex >= history.length - 1} style={{ background: '#6c757d', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12, opacity: historyIndex >= history.length - 1 ? 0.5 : 1 }}>Redo</button>
        <button data-testid="toolbar-list" aria-label="Load/List" onClick={() => setShowListOverlay(true)} style={{ background: '#337ab7', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Load/List</button>
        <button data-testid="toolbar-clear" aria-label="Clear" onClick={() => { useWorkflowStore.getState().clear(); }} style={{ background: '#888', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Clear</button>
        <button data-testid="toolbar-validate" aria-label="Validate" onClick={handleValidate} style={{ background: '#f0ad4e', color: '#000', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Validate</button>
        <button data-testid="toolbar-reload-node-types" aria-label="Reload node types" onClick={handleReloadNodeTypes} style={{ background: '#0d9488', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Reload Node Types</button>
        <button data-testid="toolbar-layout" aria-label="Auto-Layout" onClick={handleAutoLayout} style={{ background: '#6f42c1', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Auto-Layout</button>
        <button data-testid="toolbar-json" aria-label="JSON" onClick={() => setShowJsonOverlay(true)} style={{ background: '#6c757d', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>JSON</button>
        <button data-testid="toolbar-run" aria-label="Run" onClick={() => { setRunInput('Hello'); setShowRunOverlay(true); }} style={{ background: '#d9534f', color: '#fff', border: 'none', padding: '4px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>Run</button>
      </div>
      {isMobile && (
        <div style={{ display: 'flex', gap: 4, padding: 6, background: '#161616', overflowX: 'auto', borderBottom: '1px solid #333' }}>
          {palette.map((n) => (
            <button
              key={n.type}
              data-testid={'palette-' + n.type}
              aria-label={n.label}
              onClick={() => addNode(n.type)}
              style={{ flex: '0 0 auto', padding: '4px 8px', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid ' + n.color, borderRadius: 4, cursor: 'pointer', fontSize: 11 }}
            >
              {n.label}
            </button>
          ))}
        </div>
      )}
      <div style={{ display: 'flex', flex: 1, minHeight: 0 }}>
        {!isMobile && (
        <div style={{ width: 200, padding: 8, background: '#161616', color: '#d4d4d4', borderRight: '1px solid #333', overflow: 'auto' }}>
          <h4 style={{ margin: '0 0 8px' }}>Nodes</h4>
          {paletteContributors.map((contrib) => (
            <div key={contrib.id} style={{ marginBottom: 8 }}>
              <button
                onClick={() => setOpenContributors((prev) => ({ ...prev, [contrib.id]: !prev[contrib.id] }))}
                style={{ display: 'flex', alignItems: 'center', width: '100%', padding: '4px 6px', background: '#1e1e1e', color: '#d4d4d4', border: '1px solid #444', borderRadius: 4, cursor: 'pointer', fontSize: 11, fontWeight: 'bold', marginBottom: 2 }}
              >
                <span style={{ marginRight: 6 }}>{openContributors[contrib.id] !== false ? '▼' : '▶'}</span>
                {contrib.label}
                <span style={{ marginLeft: 'auto', fontSize: 9, color: '#888' }}>({contrib.nodes.length})</span>
              </button>
              {openContributors[contrib.id] !== false && contrib.nodes.map((n) => (
                <button
                  key={n.type}
                  data-testid={'palette-' + n.type}
                  aria-label={n.label}
                  onClick={() => addNode(n.type)}
                  style={{ display: 'block', width: '90%', marginLeft: '10%', marginBottom: 3, padding: '3px 4px', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid ' + n.color, borderRadius: 4, cursor: 'pointer', fontSize: 10 }}
                >
                  {n.label}
                </button>
              ))}
            </div>
          ))}
        </div>
        )}

        <div data-testid="workflow-canvas" style={{ flex: 1 }}>
          <ReactFlow
            nodes={nodes}
            edges={edges}
            onNodesChange={onNodesChange}
            onEdgesChange={onEdgesChange}
            onConnect={onConnect}
            deleteKeyCode={['Backspace', 'Delete']}
            onNodesDelete={(deleted) => setNodes((nds) => nds.filter((n) => !deleted.some((d) => d.id === n.id)))}
            onEdgesDelete={(deleted) => setEdges((eds) => eds.filter((e) => !deleted.some((d) => d.id === e.id)))}
            onNodeClick={onNodeClick}
            onSelectionChange={(sel) => {
              const e = (sel?.edges && sel.edges.length > 0) ? sel.edges[0] : null;
              setSelectedEdgeId(e ? e.id : null);
              if (e) useWorkflowStore.getState().setSelectedId(null);
            }}
            onNodeDragStop={(event, node, draggedNodes) => {
              const dragged = draggedNodes || [];
              const draggedIds = new Set(dragged.map((n) => n.id));
              setNodes((prev) => prev.map((n) => (draggedIds.has(n.id) ? (dragged.find((d) => d.id === n.id) || n) : n)));
            }}
            nodeTypes={flowNodeTypes}
            edgeTypes={edgeTypes}
            defaultEdgeOptions={{ type: 'labeled' }}
            fitView
          >
            <Controls />
            <MiniMap />
            <Background variant={BackgroundVariant.Dots} gap={12} size={1} />
          </ReactFlow>
        </div>

        {selectedEdge && !selectedNode && (
          <div style={{ width: 240, padding: 8, background: '#1e1e1e', color: '#d4d4d4', overflow: 'auto', borderLeft: '1px solid #333', fontSize: 12 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
              <strong style={{ color: '#5bc0de' }}>Edge</strong>
              <button onClick={() => setSelectedEdgeId(null)} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer', fontSize: 14 }}>×</button>
            </div>
            <div style={{ fontSize: 10, color: '#888', marginBottom: 6 }}>{selectedEdge.source} → {selectedEdge.target}</div>
            <label style={{ display: 'block', fontSize: 11, color: '#999', marginBottom: 2 }}>Condition</label>
            <input
              value={selectedEdge.condition || selectedEdge.data?.condition || ''}
              onChange={(e) => setEdges((eds: any) => eds.map((ed: any) => ed.id === selectedEdge.id ? { ...ed, condition: e.target.value, data: { ...(ed.data || {}), condition: e.target.value } } : ed))}
              placeholder='n_contracts.output.outcome == "CONTRACT_DEFINED"'
              style={{ width: '100%', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', borderRadius: 4, padding: '4px 6px', fontSize: 11, fontFamily: 'monospace' }}
            />
            <p style={{ fontSize: 9, color: '#666', marginTop: 6 }}>Leer = unconditional (Fallback). Reihenfolge: unconditional Default zuerst, dann Conditionals.</p>
          </div>
        )}

        {selectedNode && (
          <div data-testid="property-panel" style={{ width: 240, padding: 8, background: '#1e1e1e', color: '#d4d4d4', overflow: 'auto', borderLeft: '1px solid #333', fontSize: 12 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h4 style={{ margin: 0 }}>{selectedNode.id}</h4>
              <button onClick={() => setSelected(null)} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer' }}>x</button>
            </div>
            <label style={{ display: 'block', marginTop: 8 }}>Label<br />
              <input value={selectedNode.data?.label || ''} onChange={(e) => updateSelected('label', e.target.value)} disabled={selectedNode.type === 'agent' || selectedNode.type === 'context_agent_executor'} style={{ width: '100%', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', opacity: (selectedNode.type === 'agent' || selectedNode.type === 'context_agent_executor') ? 0.6 : 1 }} />
            </label>
            {/* Node Config Panel for deterministic/utility nodes */}
            {(selectedDescriptor || selectedNode.type?.startsWith('node_') || selectedNode.type === 'agent' || selectedNode.type === 'agent_followup' || selectedNode.type === 'guard' || selectedNode.type === 'mcp_call' || selectedNode.type === 'rest_call' || selectedNode.type === 'inject' || selectedNode.type === 'compact' || selectedNode.type === 'loop' || selectedNode.type === 'hitl' || selectedNode.type === 'subworkflow' || selectedNode.type === 'classify') && (
              <div style={{ marginTop: 8, borderTop: '1px solid #444', paddingTop: 8 }}>
                <NodeConfigPanel
                  node={selectedNode}
                  descriptor={selectedDescriptor}
                  onUpdate={(nodeId, args) => {
                    setNodes((prev) => prev.map((n) =>
                      n.id === nodeId ? { ...n, data: { ...n.data, args } } : n
                    ))
                  }}
                  onUpdateNodeData={(nodeId, patch) => {
                    setNodes((prev) => prev.map((n) =>
                      n.id === nodeId ? { ...n, data: { ...n.data, ...patch } } : n
                    ))
                  }}
                />
                {selectedNode.type === 'subworkflow' && (
                  <button
                    onClick={() => {
                      const ref = String(selectedNode.data?.workflowRef || '').trim();
                      if (ref) window.open(`/workflows/${encodeURIComponent(ref)}`, '_blank');
                    }}
                    disabled={!String(selectedNode.data?.workflowRef || '').trim()}
                    style={{ marginTop: 8, background: '#4f46e5', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, cursor: 'pointer', fontSize: 12, opacity: String(selectedNode.data?.workflowRef || '').trim() ? 1 : 0.5 }}
                  >
                    Edit sub-workflow in new tab
                  </button>
                )}
              </div>
            )}
            {selectedNode.type !== 'start' && selectedNode.type !== 'end' && (
              <>
                <hr style={{ border: 'none', borderTop: '1px solid #444', margin: '8px 0' }} />
                <div style={{ marginTop: 0 }}>
                  <button onClick={openInputOverlay} disabled={predecessors.length === 0} style={{ fontSize: 11, background: '#444', color: '#ddd', border: '1px solid #666', padding: '4px 8px', borderRadius: 4 }}>
                    Inputs ({predecessors.length})
                  </button>
                </div>
                {selectedNode.data && selectedNode.data.inputs && (
                  <div style={{ fontSize: 10, color: '#999', marginTop: 4 }}>
                    {selectedNode.data.inputs.map((i) => i.path || i.nodeId).join(', ')}
                  </div>
                )}
                <hr style={{ border: 'none', borderTop: '1px solid #444', margin: '8px 0' }} />
              </>
            )}
            {(selectedNode.type === 'agent' || selectedNode.type === 'context_agent_executor') && (
              <div>
                <label style={{ display: 'block', marginTop: 8 }}>Agent-Ref<br />
                  <select value={agentRef} disabled={Boolean(selectedNode.data?.customized)} onChange={(e) => {
                    const v = e.target.value;
                    setAgentRef(v);
                    updateSelected('agentRef', v);
                    let a = getAgent(v);
                    // Fallback: fetch from backend when not in local store
                    if (!a && v) {
                      (async () => {
                        try {
                          const { Api } = await import('./services/api.ts');
                          const fetched = await Api.agents.get(v);
                          if (fetched) {
                            setAgentModel(fetched.model || '');
                            setAgentPrompt(fetched.systemPrompt || '');
                            setAgentJsonOutput(Boolean(fetched.jsonOutput));
                            setAgentSchema(fetched.responseSchema ? JSON.stringify(fetched.responseSchema, null, 2) : '');
                            setAgentName(fetched.name || '');
                            setAgentVersion(fetched.version || '1.0.0');
                            setAgentCategory(fetched.category || '');
                            setAgentTemperature(typeof fetched.temperature === 'number' ? fetched.temperature : 0.3);
                            setAgentMaxTokens(typeof fetched.maxTokens === 'number' ? fetched.maxTokens : 4096);
                            setAgentTopP(typeof fetched.topP === 'number' ? fetched.topP : 1.0);
                            setAgentActive(fetched.active !== false);
                            setAgentTools(Array.isArray(fetched.tools) ? fetched.tools : []);
                            setAgentPermissionRules(Array.isArray(fetched.permissions) ? fetched.permissions : []);
                            setAgentPermissionPreset(typeof fetched.permissionPreset === 'string' ? fetched.permissionPreset : '');
                            setAgentPermissions(Array.isArray(fetched.rolesAllowed) ? fetched.rolesAllowed.join(', ') : (fetched.permissions || ''));
                            updateSelected('model', fetched.model || '');
                            updateSelected('systemPrompt', fetched.systemPrompt || '');
                            updateSelected('jsonOutput', Boolean(fetched.jsonOutput));
                            updateSelected('responseSchema', fetched.responseSchema || null);
                            updateSelected('title', fetched.name || fetched.id || v);
                            updateSelected('label', fetched.name || fetched.id || v);
                          }
                        } catch (e) { console.warn("agent fetch failed:", v, e); }
                      })();
                    }
                    if (a) {
                      setAgentModel(a.model || '');
                      setAgentPrompt(a.systemPrompt || '');
                      setAgentJsonOutput(Boolean(a.jsonOutput));
                      setAgentSchema(a.responseSchema ? JSON.stringify(a.responseSchema, null, 2) : '');
                      setAgentName(a.name || '');
                      setAgentVersion(a.version || '1.0.0');
                      setAgentCategory(a.category || '');
                      setAgentTemperature(typeof a.temperature === 'number' ? a.temperature : 0.3);
                      setAgentMaxTokens(typeof a.maxTokens === 'number' ? a.maxTokens : 4096);
                      setAgentTopP(typeof a.topP === 'number' ? a.topP : 1.0);
                      setAgentActive(a.active !== false);
                      setAgentTools(Array.isArray(a.tools) ? a.tools : []);
                      setAgentPermissionRules(Array.isArray(a.permissions) ? a.permissions : []);
                      setAgentPermissionPreset('');
                      setAgentPermissions(Array.isArray(a.rolesAllowed) ? a.rolesAllowed.join(', ') : (a.permissions || ''));
                      updateSelected('model', a.model || '');
                      updateSelected('systemPrompt', a.systemPrompt || '');
                      updateSelected('jsonOutput', Boolean(a.jsonOutput));
                      updateSelected('responseSchema', a.responseSchema || null);
                      updateSelected('title', a.name || a.id);
                      updateSelected('label', a.name || a.id);
                    }
                  }} style={{ width: '100%', background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', opacity: selectedNode.data?.customized ? 0.6 : 1 }}>
                    {selectedNode.data?.customized && <option value={agentRef}>{'custom (' + (agentRef || 'inline') + ')'}</option>}
                    <option value="">-- neu / inline --</option>
                    {(() => {
                      const groups = new Map<string, any[]>();
                      for (const a of agents) {
                        const cat = (a.category || '').trim() || 'Ohne Kategorie';
                        if (!groups.has(cat)) groups.set(cat, []);
                        groups.get(cat)!.push(a);
                      }
                      return [...groups.entries()].sort((x, y) => x[0].localeCompare(y[0])).map(([cat, opts]) => (
                        <optgroup key={cat} label={cat}>
                          {opts.map((a: any) => (
                            <option key={a.id} value={a.id}>{a.id} ({a.name || a.model})</option>
                          ))}
                        </optgroup>
                      ));
                    })()}
                    {agentRef && !agents.some((a) => a.id === agentRef) && (
                      <option value={agentRef}>{agentRef} (unbekannt)</option>
                    )}
                  </select>
                </label>
                <div style={{ marginTop: 8 }}>
                  <button onClick={openAgentOverlay} style={{ fontSize: 11, background: '#337ab7', color: '#fff', border: 'none', padding: '4px 8px', borderRadius: 4 }}>
                    Edit Agent Config
                  </button>
                </div>
                <div style={{ fontSize: 10, color: '#999', marginTop: 4 }}>
                  {agentRef ? 'Ref: ' + agentRef : 'Inline (kein Ref)'} · {agentModel || 'no model'}
                </div>
              </div>
            )}
            {selectedNode.type === 'decision' && (
              <DecisionBranchesEditor
                node={selectedNode}
                onUpdate={(nodeId, patch) => {
                  setNodes((prev) => prev.map((n) =>
                    n.id === nodeId ? { ...n, data: { ...n.data, ...patch } } : n
                  ))
                }}
              />
            )}
            {selectedNode.type === 'start' && (
              <label style={{ display: 'block', marginTop: 8 }}>Structure (JSON)<br />
                <textarea
                  value={selectedNode.data?.structure || ''}
                  onChange={(e) => updateSelected('structure', e.target.value)}
                  placeholder={'{\n  "field": "type"\n}'}
                  style={{ width: '100%', height: 100, background: '#2d2d2d', color: '#d4d4d4', border: '1px solid #555', fontFamily: 'monospace', fontSize: 11 }}
                />
              </label>
            )}
            {selectedNode.type === 'classify' && (
              <div style={{ marginTop: 8 }}>
                <div style={{ fontSize: 11, color: '#999', marginBottom: 4 }}>
                  Input kommt über Context-Refs (Inputs-Button). Ergebnis: chosen values in State + <code>low_margin</code> für guard-Nodes.
                </div>
                <button onClick={() => setShowDecisionOverlay(true)} style={{ padding: '6px 12px', background: '#7c3aed', color: '#fff', border: 'none', borderRadius: 4, cursor: 'pointer', fontSize: 12 }}>
                  ⚙ Decision Model Config
                </button>
                {selectedNode.data?.args?.questions && (
                  <div style={{ fontSize: 10, color: '#5bc0de', marginTop: 4 }}>
                    {(selectedNode.data.args.questions as any[]).length} question(s) configured
                  </div>
                )}
              </div>
            )}
            <div style={{ marginTop: 8 }}>
              <div style={{ fontSize: 11, color: '#999', marginBottom: 4 }}>Gewählte Inputs (Context-Refs)</div>
              {Array.isArray(selectedNode.data?.contextRefs) && selectedNode.data.contextRefs.length > 0 ? (
                <div style={{ fontSize: 10, color: '#999', marginTop: 2 }}>
                  {selectedNode.data.contextRefs.join(', ')}
                </div>
              ) : (
                <div style={{ fontSize: 10, color: '#555', marginTop: 2 }}>Keine — "Inputs"-Button nutzen</div>
              )}
            </div>
            <label style={{ display: 'block', marginTop: 8 }}>
              <input type="checkbox" checked={Boolean(selectedNode.data?.checkContract)} onChange={(e) => updateSelected('checkContract', e.target.checked)} />
              {' '}Check Contract (JSON response is a contract to validate)
            </label>
            <SchemaSource value={(selectedNode.data?.outputContract) || null} onChange={(schema) => updateSelected('outputContract', schema)} label="Output Contract (Schema)" />
            {selectedNode.data && selectedNode.data.inputs && (
              <div style={{ fontSize: 10, color: '#999', marginTop: 4 }}>
                {selectedNode.data.inputs.map((i) => i.path || i.nodeId).join(', ')}
              </div>
            )}
          </div>
        )}

        {showInputOverlay && selectedNode && (
          <div style={{ position: 'fixed', top: 0, left: 0, right: 0, bottom: 0, background: 'rgba(0,0,0,0.7)', display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 1000 }}>
            <div style={{ background: '#2d2d2d', padding: 16, borderRadius: 8, width: 480, maxHeight: '80vh', overflow: 'auto', color: '#d4d4d4', fontSize: 12 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
                <h3 style={{ margin: 0 }}>Select input sources</h3>
                <button onClick={() => setShowInputOverlay(false)} style={{ background: 'none', border: 'none', color: '#999', cursor: 'pointer', fontSize: 16 }}>x</button>
              </div>
              <p style={{ fontSize: 11, color: '#999', margin: '0 0 8px' }}>Choose predecessor nodes whose JSON output should be fed as input.</p>
              {predecessors.map((p) => {
                const treeValue = resolveOutputTree(p);
                return (
                <div key={p.id} style={{ marginBottom: 10, padding: 8, border: '1px solid #555', borderRadius: 4 }}>
                  <div style={{ fontWeight: 'bold', marginBottom: 4 }}>{String((p.data && (p.data.title || p.data.label)) || p.id)} <span style={{ color: '#999', fontWeight: 'normal' }}>({p.id} · {p.type})</span></div>
                  <TreeNode value={treeValue} path={[]} nodeId={p.id} selected={selectedInputs} onToggle={toggleInput} />
                </div>
                );
              })}
              <div style={{ marginTop: 8 }}>
                <button onClick={applyInputs} style={{ background: '#337ab7', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4, marginRight: 8 }}>Apply</button>
                <button onClick={() => setShowInputOverlay(false)} style={{ background: '#555', color: '#fff', border: 'none', padding: '6px 12px', borderRadius: 4 }}>Cancel</button>
              </div>
            </div>
          </div>
        )}

        {sharedOverlays}

        {showDecisionOverlay && selectedNode && selectedNode.type === 'classify' && (
          <DecisionConfigOverlay
            open={true}
            args={selectedNode.data?.args || null}
            onChange={(args) => updateSelected('args', args)}
            onClose={() => setShowDecisionOverlay(false)}
          />
        )}

        {showAgentOverlay && selectedNode && (selectedNode.type === 'agent' || selectedNode.type === 'context_agent_executor') && (
          <AgentConfigOverlay
            open={true}
            agent={agentForm()}
            onChange={(patch) => {
              if (patch.name !== undefined) setAgentName(patch.name);
              if (patch.version !== undefined) setAgentVersion(patch.version);
              if (patch.category !== undefined) setAgentCategory(patch.category);
              if (patch.model !== undefined) setAgentModel(patch.model);
              if (patch.temperature !== undefined) setAgentTemperature(patch.temperature);
              if (patch.maxTokens !== undefined) setAgentMaxTokens(patch.maxTokens);
              if (patch.topP !== undefined) setAgentTopP(patch.topP);
              if (patch.permissions !== undefined) setAgentPermissions(patch.permissions);
              if (patch.prompt !== undefined) setAgentPrompt(patch.prompt);
              if (patch.jsonOutput !== undefined) setAgentJsonOutput(patch.jsonOutput);
              if (patch.schema !== undefined) setAgentSchema(patch.schema);
              if (patch.tools !== undefined) setAgentTools(patch.tools);
if (patch.permissionRules !== undefined) setAgentPermissionRules(patch.permissionRules);
if (patch.permissionPreset !== undefined) setAgentPermissionPreset(patch.permissionPreset);
              if (patch.guardrailsInput !== undefined) setAgentGuardrailsInput(patch.guardrailsInput);
              if (patch.guardrailsOutput !== undefined) setAgentGuardrailsOutput(patch.guardrailsOutput);
              if (patch.hooks !== undefined) setAgentHooks(patch.hooks);
              if (patch.dataPolicyRules !== undefined) setAgentDataPolicyRules(patch.dataPolicyRules);
              if (patch.mode !== undefined) setAgentMode(patch.mode);
              if (patch.skills !== undefined) setAgentSkills(patch.skills);
              if (patch.ownerId !== undefined) setAgentOwnerId(patch.ownerId);
              if (patch.maxTurns !== undefined) setAgentMaxTurns(patch.maxTurns);
              if (patch.maxCost !== undefined) setAgentMaxCost(patch.maxCost);
              if (patch.active !== undefined) setAgentActive(patch.active);
              if (patch.requiresHITL !== undefined) setAgentRequiresHITL(patch.requiresHITL);
            }}
            onClose={() => setShowAgentOverlay(false)}
            onSave={() => { saveAgentOverlayToNode(); setShowAgentOverlay(false); }}
            onSaveRef={() => { saveAgentOverlayRef(); }}
            onSaveToFile={handleSaveAgentRefToFile}
            onResetToRef={() => { resetAgentOverlayToRef(); }}
            showWorkflowActions={true}
          />
        )}

      </div>
      <Toast message={toast} onClose={() => setToast(null)} />
      <ConfirmDialog
        message={confirmState?.message ?? null}
        onConfirm={() => { confirmState?.onConfirm(); setConfirmState(null); }}
        onCancel={() => setConfirmState(null)}
      />
    </div>
  );
}
