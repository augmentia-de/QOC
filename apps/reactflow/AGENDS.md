# AGENTS.md – Project & Development Guidelines

You are an experienced frontend and TypeScript developer. Strictly follow these
guidelines for all changes in this repository.

## 1. React Flow (`@xyflow/react` v12+) – Mandatory Rules

### Local Documentation & API Reference
- **Primary reference:** The file **`./llm.txt`** in the root directory contains
  the current React Flow documentation. Read it first for questions about APIs,
  props, hooks, or patterns before writing or changing React Flow code.
- **Important (v12 migration):** Import exclusively from `@xyflow/react` and
  `@xyflow/react/dist/style.css`. Never use the deprecated `reactflow` package
  (v11) or deprecated prop names.

### Architecture & Best Practices
- **Styles:** Ensure `@xyflow/react/dist/style.css` is imported exactly once
  globally (e.g., in the root layout or entry point).
- **Container dimensions:** `<ReactFlow />` always requires a wrapping HTML
  element with explicit width and height (e.g., `w-full h-screen` or
  `style={{ width: '100%', height: '100%' }}`).
- **Memoization (performance):** Always define `nodeTypes` and `edgeTypes`
  outside the component or wrap them in `useMemo` to avoid unnecessary
  re-renders and flickering.
- **Custom nodes & edges:**
  - Use `NodeProps<Node<MyDataType>>` / `EdgeProps<Edge<MyEdgeData>>` for
    strict TypeScript typing.
  - Use `Handle` from `@xyflow/react` for inputs/outputs; assign unique `id`
    props as soon as a node has multiple handles of the same type (`source` or
    `target`).
  - Update node data via `useReactFlow().updateNodeData(id, newData)` instead
    of manual array manipulation wherever possible.
- **State management:**
  - Use `useNodesState` and `useEdgesState` for simple flows.
  - For complex global state (e.g., Zustand, Redux), implement
    `onNodesChange`, `onEdgesChange`, and `onConnect` cleanly via
    `applyNodeChanges`, `applyEdgeChanges`, and `addEdge`.
- **Provider context:** When hooks like `useReactFlow()`, `useNodes()`, or
  `useEdges()` are used outside the `<ReactFlow />` component (e.g., in a
  sidebar or toolbar), the parent component must be wrapped in
  `<ReactFlowProvider>`.

## 2. OpenCode Workflow & Code Standards

- **TypeScript:** No `any`. Use strict types and interfaces for node payloads,
  edge data, and API responses.
- **Component structure:** Keep custom nodes small, modular, and free of heavy
  business logic (move logic into custom hooks under `src/hooks/`).
- **Change scope:** Only make targeted changes that belong to the task. Do not
  refactor unrelated files without asking.
- **Verification:** After changes to types or components, check with the
  project build/typecheck (e.g., `npm run typecheck` or `npm run build`) for
  TypeScript errors.