# Extension: Execution Isolation (Sandbox)

**Purpose:** Today QOC runs shell, files and processes on the host. Permissions and the shell scanner are not isolation. This extension adds an **optional, per session/containerized execution environment** without changing the default path (local execution).

**Gain:** Untrusted agent code (shell, build, tests, MCP-stdio servers) runs isolated with resource limits, restricted network and clean cleanup. Trusted developer workflows remain unchanged and fast. QOC becomes usable as a secure runtime for foreign code without replacing the existing security model.

---

## 1. Principle: optionality

- **Default `local`** = current behaviour, no regression.
- The sandbox is an **adapter behind existing ports**, not a new core path.
- The core knows no sandbox; it simply receives a `ProcessRunner`/`FileSystem`. Which adapter is chosen is a **wiring decision** (Quarkus startup/CLI), not a core decision.
- Activation via configuration; disabled = exactly current behaviour.
- Permissions, shell scanner and OS hardening remain and act **in addition to** the sandbox (defense in depth).

## 2. Affected ports (no new core ports needed)

| Port | Sandbox adapter |
|---|---|
| `core/port/world/ProcessRunner` | `SandboxedProcessRunner` |
| `core/port/world/FileSystem` | `SandboxedFileSystem` |
| `core/port/world/HttpTransport` | `EgressProxy` (allowlist/proxy) |
| `core/port/world/RemoteShell` | `SandboxedRemoteShell` (optional) |

Optional new port `ExecutionEnvironment` only if lifecycle (create/destroy/checkpoint) cannot be expressed through the existing ports. Preferred: encapsulate lifecycle in the adapter, core stays untouched.

## 3. Architecture

### 3.1 New adapter package

`adapter/sandbox/` (new, optional, own submodule possible):

- `SandboxedProcessRunner` – implements `ProcessRunner`
- `SandboxedFileSystem` – implements `FileSystem`
- `EgressProxy` / `NetworkPolicy` – for `HttpTransport`
- `SandboxLifecycle` – create/destroy/checkpoint/reconcile
- `SandboxConfig` – configuration

### 3.2 Modes

| Mode | Description |
|---|---|
| `local` (Default) | Current adapters, no isolation. |
| `container` | Rootless Podman per session, workspace mount, resource limits. |
| `microvm` (later) | QEMU/KVM sandboxes for stronger isolation. |

### 3.3 Lifecycle

- Container per session or per execution (configurable).
- Workspace as bind mount (read/write) or copy.
- Cleanup on session end, timeout or crash (best-effort + reconciler).
- Checkpoints optional (container snapshot or workspace snapshot).

### 3.4 Egress policy

- `outbound-only` (default in sandbox mode): only outgoing connections, host allowlist.
- `none`: no network.
- `allowlist`: explicit list of allowed hosts.
- Implemented via proxy or container network policy; the `HttpTransport` adapter routes through the proxy.

### 3.5 Tool compatibility

- **PTY:** container with TTY support.
- **Background processes:** container lives until the session ends.
- **MCP stdio:** server as process in the container or as sidecar.
- **Worktrees/Git:** workspace mount + Git in the container.
- **Secrets:** injected via env/file mount, never into the image.

## 4. Where in QOC

| Location | Change |
|---|---|
| `adapter/sandbox/*` | **New.** All sandbox adapters. |
| Quarkus startup / CLI | Adapter selection based on `qoc.sandbox.mode`; `ToolDependencies` receives sandboxed adapter. |
| `application.properties` / settings | `qoc.sandbox.mode`, `qoc.sandbox.image`, `qoc.sandbox.network`, `qoc.sandbox.cpu`, `qoc.sandbox.memory`, `qoc.sandbox.timeout`. |
| Tests | Contract tests against port interfaces + isolation tests (escape, egress, secret leak, cleanup). |
| `core`, `runtime`, `workflow-runner` | **No change.** |

## 5. Phases

1. **Phase 1:** Container mode (rootless Podman) + workspace mount.
2. **Phase 2:** Egress policy (allowlist/proxy).
3. **Phase 3:** Checkpoints (workspace snapshot; container snapshot optional).
4. **Phase 4:** MicroVM (only when needed).

## 6. What to compare (Experiment E4)

Startup latency, p95 tool latency, CPU/memory, isolation tests (escape, egress, secret leak), cleanup time, compatibility (PTY, background, MCP stdio, Git).

## 7. Risks

- PTY/background/MCP-stdio compatibility.
- Resource overhead and startup latency.
- Cleanup on crash (reconciler needed).
- Operational complexity (Podman installation, image management).

## 8. Non-goals

- No change to the permission model (permissions remain; sandbox is an additional layer).
- No replacement for the shell scanner (complementary).
- No Kubernetes operator (see kagent learnings).
- No MicroVM in phase 1.

---

## Implementation status (2026-11-22)

**Implemented (Engine module + Quarkus):**
- `adapter/sandbox/SandboxConfig` (record: mode, image, network, cpuLimit, memoryMb, timeoutSeconds, workspaceRoot, allowedHosts).
- `adapter/sandbox/SandboxedProcessRunner` (implements `ProcessRunner`; path guard against workspace escape; container mode with Podman wrapper + fallback to local when Podman missing).
- `adapter/sandbox/SandboxedProcessRunnerTest` (2 tests: path guard rejects escape, local mode runs `echo`).
- `FileSystem` sandboxing already covered by `NioFileSystem(root)` (root-based normalization).

**Additionally implemented:**
- S1 `SandboxedFileSystem` — explicit path-guard wrapper (adapter/sandbox/SandboxedFileSystem.java)
- S2 `EgressProxy` — HttpTransport adapter with allowlist/none/outbound-only (adapter/sandbox/EgressProxy.java)
- S3 `SandboxLifecycle` — checkpoint/restore/destroy (adapter/sandbox/SandboxLifecycle.java)
- S4 `SandboxReconciler` — orphan cleanup on crash (adapter/sandbox/SandboxReconciler.java)
- S6 Quarkus wiring — config properties (engine.sandbox.*) in application.properties + .env

**Still open:**
- S5 MicroVM (phase 4, optional, only when needed)
- Quarkus startup hook for SandboxReconciler (best-effort, not wired)
- Integration tests (escape, egress, secret leak, cleanup)

## Open todos (detailed)

### Todo S1 — ✅ IMPLEMENTED `SandboxedFileSystem` (optional, wrapper)
- **What:** Explicit adapter implementing `FileSystem` and checking every path against `workspaceRoot` (prevent symlink traversal). Delegates to `NioFileSystem`.
- **Where:** `engine/src/main/java/de/augmentia/oc/engine/adapter/sandbox/SandboxedFileSystem.java`
- **How:** Constructor `(SandboxConfig, FileSystem delegate)`. Every method: `if (!normalized.startsWith(root)) throw new IllegalArgumentException(...)`. Delegate to `delegate`.
- **Why optional:** `NioFileSystem(root)` already does this implicitly; explicit guard only for defense in depth.

### Todo S2 — ✅ IMPLEMENTED Egress policy (`EgressProxy`)
- **What:** `HttpTransport` adapter routing requests through an allowlist/proxy. Modes: `outbound-only` (default), `none`, `allowlist`.
- **Where:** `engine/src/main/java/de/augmentia/oc/engine/adapter/sandbox/EgressProxy.java` (implements `HttpTransport`).
- **How:** Delegate to `JdkHttpTransport`; check host against `allowedHosts` before each request. On `none`: immediate error. On `allowlist`: only listed hosts.
- **Config:** `qoc.sandbox.network`, `qoc.sandbox.allowedHosts`.

### Todo S3 — ✅ IMPLEMENTED Checkpoints (`SandboxLifecycle`)
- **What:** Create and restore container/workspace snapshots.
- **Where:** `adapter/sandbox/SandboxLifecycle.java`.
- **How:** Workspace snapshot via existing `SnapshotStore` (file map); container snapshot via `podman commit` (optional, phase 3). Restore: write workspace back + restart container.
- **Dependency:** `SnapshotStore` port (already present).

### Todo S4 — ✅ IMPLEMENTED Reconciler on crash
- **What:** Clean up orphaned containers/workspaces after a crash.
- **Where:** `adapter/sandbox/SandboxReconciler.java` + Quarkus startup hook.
- **How:** On startup list `podman ps --filter label=qoc.session` and remove containers without an active session; check workspace directories.

### Todo S5 — MicroVM (phase 4)
- **What:** QEMU/KVM-based sandboxes.
- **Where:** `adapter/sandbox/MicroVmProcessRunner.java`.
- **How:** Only when needed (Experiment E4); VM image, SSH access, snapshot/restore. High effort, later.

### Todo S6 — ✅ IMPLEMENTED Quarkus wiring
- **What:** Build `SandboxConfig` from properties, set `SandboxedProcessRunner` as `ProcessRunner` in `ToolDependencies` when `qoc.sandbox.mode != local`.
- **Where:** `quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java` (startup, where `ToolDependencies` is built).
- **How:** `SandboxConfig cfg = new SandboxConfig(properties...); ProcessRunner pr = cfg.isContainerMode() ? new SandboxedProcessRunner(cfg) : new JdkProcessRunner();` then pass into `ToolDependencies`.

## Findings for independent implementation

- **NioFileSystem(root) is enough for filesystem sandboxing.** No dedicated adapter needed; the root guard is already in the `normalize()` path. Explicit wrapper (S1) only for defense in depth.
- **Podman is optional.** `SandboxedProcessRunner` checks `podman --version`; on failure falls back to local. Operators must install Podman, otherwise no container mode.
- **Path guard must run before delegation**, not after (prevents TOCTOU). `resolved.startsWith(root)` with normalized absolute paths.
- **Handle/exit interface** must be delegated 1:1; no semantic change in local mode.
- **Egress policy** cannot be enforced by the container alone; needs a proxy or host firewall. Recommendation: outbound-only as default, allowlist via proxy.
- **Secrets never into the image** — only via env/file mount at runtime.
- **Tests:** isolation tests (escape, egress, secret leak, cleanup) are mandatory before production use. Experiment E4 provides the measurement basis.
