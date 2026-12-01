# Storage — In-Memory, Unified Config, Alternatives, Multi-Memory

> Consolidated from `engineering/storage.md`, `engineering/storage.md`, `engineering/storage.md`, `engineering/storage.md` (2026-12-01).

## InMemory

# In-Memory Runtime

> **Purpose:** Description of a fully volatile runtime in which all
> storage and coordination ports are replaced by in-memory adapters.
> No restart recovery, but consistent and fault-tolerant execution
> within the process lifetime.
>
> **Status:** 2026-11-09
>
> **Scope:** Complements [`engineering/storage.md`](./storage.md)
> and [`engineering/core.md`](./core.md). In case of contradictions, the spec under
> [`spec/`](../spec/README.md) applies.

## 1. Target picture

An **In-Memory Runtime** is an operating mode in which the entire
engine state lives on the heap of the running process:

- no database,
- no network storage,
- no persistence,
- no resumption after a restart.

In exchange:

- minimal latency (no I/O round-trips),
- simple deployment topology (single process),
- deterministic tests,
- full use of the existing ports and invariants.

**Guiding principle:** *Fault tolerance within the process, no durability
beyond the process.*

## 2. Guarantees and limits

### 2.1 Guarantees

| Guarantee | Implementation |
|---|---|
| A step is atomic (no half-state) | Commit at step end under per-session lock |
| At most one execution per session | `ClaimStore` as `ConcurrentHashMap` |
| Tool call visible before side effect (G-03) | In-memory journal, append before execution |
| Exactly one terminal event per execution | `Coordinator` publishes once |
| Consistent reads | Immutable snapshots (`List.copyOf`, `Map.copyOf`) |
| No data loss on exception/timeout | Discard buffer or commit deliberately |
| Isolation between sessions | Per-session lock, no global hot-path locks |

### 2.2 Deliberate limits

| Not guaranteed | Reason |
|---|---|
| Lossless restart | State lives only on the heap |
| Crash recovery | No durable journal |
| Multi-node / HA | No shared store |
| Audit across process boundaries | No persisted events |
| Large histories over weeks | Memory limit |
| Duplicate external side effects on crash | Only idempotency helps |

## 3. Architecture

```
┌──────────────────────────────────────────────────────────────┐
│ Process (JVM or Native Image)                                │
│                                                              │
│  Engine / Coordinator / ExecutionRunner                      │
│    │                                                         │
│    ▼                                                         │
│  RuntimeState (authoritative, on the heap)                    │
│    ├─ sessions        ConcurrentHashMap<SessionId, Session>  │
│    ├─ conversations   Map<SessionId, AppendList<Message>>    │
│    ├─ journal         Map<AggregateId, EventList + AtomicLong>│
│    ├─ claims          ConcurrentHashMap<SessionId, Claim>    │
│    ├─ approvals       Map<ProjectId, Set<SavedApproval>>     │
│    ├─ instructions    Map<SessionId, State> + BlobMap        │
│    ├─ workspaces      Map<SessionId, WorkspaceState>         │
│    ├─ credentials     Map<Id, Credential>                    │
│    ├─ snapshots       Map<SnapshotId, Map<Path, byte[]>>     │
│    ├─ toolOutputs     Content-addressed Map + LRU            │
│    └─ toolCache       LRU                                   │
│                                                              │
│  The world stays real:                                       │
│    ProviderAdapter, FileSystem, ProcessRunner,               │
│    HttpTransport, RemoteShell, EmailClient                   │
└──────────────────────────────────────────────────────────────┘
```

**Important:** "All ports in-memory" applies to the **storage and
coordination ports**. The **world ports** (LLM, file system, processes, HTTP,
email) remain real adapters — otherwise it would be a simulation. For tests
there are additional fake adapters (record/replay, `FixedClock`, stub provider).

## 4. Port → In-memory adapter

> **Note (minimal mode):** The in-memory mode is trimmed to the minimum.
> Only the ports needed for direct execution have real adapters:
> `SessionStore`/`SessionReader`, `ConversationStore`, `Journal`, `ClaimStore`,
> `SessionWorkspaceStore` (folded into `SessionStore`) and `ToolOutputStore`
> (LRU-bounded). All other ports (`ApprovalStore`, `InstructionStore`,
> `CredentialStore`, `SnapshotStore`, `ToolResultCache`) are served by no-op
> adapters and hold no state. `MemoryBudget` is no longer used.

### 4.1 Storage ports

| Port | Adapter | Data structure | Notes |
|---|---|---|---|
| `SessionStore` / `SessionReader` | `InMemorySessionStore` | `ConcurrentHashMap<SessionId, SessionInfo>`; inbox as `ArrayDeque<InboxEntry>` per session | Inbox access under session lock; `list()` returns snapshot |
| `ConversationStore` / `Conversation` | `InMemoryConversationStore` | per session `ArrayList<StoredMessage>` + `AtomicLong seq` | `nextSeq` = `incrementAndGet`; `deleteFrom` = truncate under lock |
| `Journal` | `InMemoryJournal` | per aggregate `ArrayList<StoredEvent>` + `AtomicLong seq`; optional ring buffer | `append` under lock; `history` immutable; retention per ring/config |
| `ClaimStore` | `InMemoryClaimStore` | `ConcurrentHashMap<SessionId, Claim>` | `acquire` = `putIfAbsent`; `release` = `remove`; optional lease timestamp |
| `ApprovalStore` | `NoOpApprovalStore` | – | No-op in minimal mode |
| `InstructionStore` | `NoOpInstructionStore` | – | No-op in minimal mode |
| `SessionWorkspaceStore` | `InMemorySessionStore` (folded) | `Map<SessionId, WorkspaceState>` | small, non-critical |
| `CredentialStore` | `NoOpCredentialStore` | – | No-op in minimal mode |
| `SnapshotStore` | `NoOpSnapshotStore` | – | No-op in minimal mode (no revert) |
| `ToolOutputStore` | `InMemoryToolOutputStore` | `Map<String, byte[]>` (content-addressed) + LRU (max 256) | Limit per blob and globally |
| `ToolResultCache` | `NoOpToolResultCache` | – | No-op in minimal mode |

### 4.2 Runtime/human ports

| Port | Adapter | Data structure | Notes |
|---|---|---|---|
| `Clock` | `SystemClock` / `FixedClock` | – | testable |
| `SessionWake` | `DirectSessionWake` | direct `Coordinator.wake` | possibly on a virtual thread |
| `ApprovalSource` | `InMemoryApprovalSource` | `Map<RequestId, CompletableFuture<ApprovalResult>>` | blocks until answer/timeout |
| `QuestionSource` | `InMemoryQuestionSource` | `Map<QuestionId, CompletableFuture<Answer>>` | same |
| `PolicySource` | `StaticPolicySource` | `List<PolicyStatement>` | immutable |
| `NotificationChannel` | `InMemoryNotificationChannel` | `List<Notification>` | for UI/SSE |
| `EventBus` | `InProcessEventBus` | subscriber list + `publishLive` | SSE integration |

### 4.3 World ports (remain real)

| Port | Adapter | Note |
|---|---|---|
| `ProviderAdapter` | `HttpProviderAdapter` | network/streaming; `FakeProvider` for tests |
| `FileSystem` | `NioFileSystem` / `CachedFileSystem` | real files |
| `ProcessRunner` | `JdkProcessRunner` / `SandboxedProcessRunner` | real processes |
| `HttpTransport` | `JdkHttpTransport` | real HTTP |
| `RemoteShell` | `MinaSshRemoteShell` | real SSH |
| `EmailClient` | SMTP/IMAP adapter | real emails |
| `InstructionLoader` | `NioInstructionLoader` | real files |

## 5. Concurrency and consistency

**Rules from the spec:**

- **X-2:** one virtual thread per execution.
- **X-3:** tool calls within a step run in parallel, quota max. 8 (FIFO).
- **X-4:** no I/O under lock; `ReentrantLock` only around state change.
- **X-5:** no `ThreadLocal` for session context; session ID is passed through.
- **X-8:** waiting sessions occupy no thread (inbox).

**Locking model:**

```
per session:  ReentrantLock sessionLock
global:       no global locks in the hot path
readers:      immutable snapshots (List.copyOf, Map.copyOf)
sequences:    AtomicLong per aggregate
```

**Commit model per step:**

```
lock(session):
  1. Write events and projections into a buffer
  2. Execute tool calls (outside the lock!)
  3. Add results + ToolSuccess/ToolFailed to the buffer
  4. Commit: apply buffer to Journal/Conversation/Session
unlock
```

Thus there is **no half-persisted step**. If the step fails before the
commit, the buffer is discarded; the state remains consistent.

## 6. Fault tolerance without restart

| Failure | Behavior |
|---|---|
| **Tool exception** | `ToolFailed` event, error to the model, step continues |
| **Provider error (transient)** | Retry with backoff (`RetryPolicy`) |
| **Provider error (permanent)** | `ExecutionFailed`, claim released |
| **Timeout** | Tool/provider timeout, typed error |
| **Thread interrupt** | `Aborted`/`Interrupted`, terminal event |
| **Cancel by user** | Interrupt + `TaskCancelled`/`ExecutionInterrupted` |
| **Exception in runner** | `ExecutionFailed`, cleanup, claim released |
| **OOM risk** | Memory budget + backpressure (see §7) |
| **Shutdown (SIGTERM)** | Stop admission, interrupt executions, attempt terminal events |

### Effect ledger (optional)

```
Map<CallId, ToolEffect> effects

before tool:
    if effects contains callId && succeeded → return cached result
execute tool
after tool:
    effects.put(callId, result)
```

This prevents duplicate side effects on retries **within** the process.
For external tools, also pass an `IdempotencyKey` to the provider.

**Limit:** A crash between side effect and ledger entry is not detectable
without persistence. Therefore tools should be idempotent.

## 7. Memory budget and backpressure

| Limit | Default suggestion | Behavior on exceed |
|---|---|---|
| Max sessions | 1,000 | reject new session (HTTP 429/503) |
| Max total bytes | 512 MB – 2 GB (heap-dependent) | reject admission, evict finished sessions |
| Max messages/session | 10,000 | force compaction or reject |
| Max journal events/session | 50,000 (ring buffer) | discard oldest events (finished sessions only) |
| Max tool output/blob | 1–8 MB | reject or spill to FS (hybrid) |
| Max snapshot size | 64 MB | reject or move to FS |
| Max ToolResultCache | 10,000 entries / 128 MB | LRU eviction |
| Max background tasks | 4 global, 2/session | semaphore |

**Rules:**

- Only **finished** sessions may be evicted. Running sessions never.
- Eviction produces a `SessionEvicted` event (UI/audit).
- `MemoryBudget` counts bytes per category (messages, events, tool outputs,
  snapshots, caches) and checks **before** the commit.
- Under high pressure: reject new prompts with `429`/`503`, do not let it
  run into OOM.

## 8. Failure matrix

| Failure | State | Result |
|---|---|---|
| Exception in step | Buffer discarded, session consistent | safe |
| Provider timeout | Retry or `ExecutionFailed` | safe |
| Tool hangs | Timeout/cancel, `ToolFailed` | safe |
| JVM crash | **everything gone** | no result |
| OOM | Process dies | everything gone |
| Shutdown | Terminal events attempted, then gone | no resume |
| Restart | empty state | no recovery |

This is the deliberate boundary: **fault tolerance within the process, no
durability beyond the process.**

## 9. Configuration

```properties
# profile "memory"
engine.storage=memory
engine.memory.max-sessions=1000
engine.memory.max-bytes=314572800
engine.memory.max-tool-output-bytes=8388608
engine.memory.max-snapshot-bytes=67108864
engine.memory.max-messages-per-session=10000
engine.memory.journal-ring-events=50000
engine.memory.evict-finished=true
engine.recovery.enabled=false
```

**Startup guard:** If `engine.storage=memory` and `engine.db.kind` is set,
warn or fail fast. No silent mixed operation. The existing switch
`engine.db.kind=sqlite` remains unaffected.

## 10. Use cases

| Suitable | Not suitable |
|---|---|
| Local desktop/CLI agent (single user) | Multi-user production server |
| Tests, CI, deterministic E2E runs | HA/cluster with failover |
| Ephemeral assistants ("one run, then gone") | Audit/compliance requirements |
| Edge/embedded scenarios | Long histories over weeks |
| Prototyping, demos | Large snapshots/tool outputs |

## 11. Optional "soft persistence" (not part of the guarantee)

| Option | Benefit | Effort |
|---|---|---|
| **Debug dump on shutdown** (JSON: sessions, journal, conversation) | Post-mortem, support | small |
| **Periodic snapshot to disk** (write-behind) | Emergency recovery | medium |
| **Journal WAL on disk** | Restart-capable | large (then hybrid) |

If "no restart" applies, these options are **not** needed. A debug dump is
still useful.

## 12. Detailed implementation

### 12.1 Package structure

```
qoc/
├─ engine/
│  └─ src/main/java/de/augmentia/oc/engine/
│     ├─ core/port/...                         # unchanged (single source)
│     ├─ core/model/...                        # unchanged (single source)
│     ├─ runtime/...                           # unchanged (single source)
│     ├─ adapter/memory/                       # NEW
│     │  ├─ RuntimeState.java                  # container for all in-memory stores
│     │  ├─ MemoryBudget.java                  # byte accounting + limits
│     │  ├─ MemoryStores.java                  # bundle/facade
│     │  ├─ InMemorySessionStore.java
│     │  ├─ InMemoryConversationStore.java
│     │  ├─ InMemoryJournal.java
│     │  ├─ InMemoryClaimStore.java
│     │  ├─ InMemoryApprovalStore.java
│     │  ├─ InMemoryInstructionStore.java
│     │  ├─ InMemorySessionWorkspaceStore.java
│     │  ├─ InMemoryCredentialStore.java
│     │  ├─ InMemorySnapshotStore.java
│     │  ├─ InMemoryToolOutputStore.java
│     │  ├─ InMemoryToolResultCache.java
│     │  ├─ InMemoryApprovalSource.java
│     │  ├─ InMemoryQuestionSource.java
│     │  ├─ StaticPolicySource.java
│     │  ├─ InMemoryNotificationChannel.java
│     │  ├─ InProcessEventBus.java
│     │  ├─ DirectSessionWake.java
│     │  ├─ SystemClock.java
│     │  └─ MemoryLimitExceeded.java           # typed error
│     └─ runtime/wiring/                       # NEW
│        ├─ StorageKind.java                   # MEMORY | SQLITE | POSTGRES
│        ├─ Stores.java                        # record of all ports
│        └─ StorageFactory.java                # single switch
├─ quarkus/
│  └─ src/main/java/de/augmentia/oc/engine/http/
│     ├─ Engine.java                           # uses StorageFactory
│     ├─ StorageProducers.java                 # optional: CDI producer
│     └─ DatabaseMigration.java                # disabled in memory mode
└─ engine/src/test/java/de/augmentia/oc/engine/
   └─ adapter/contract/                        # NEW: shared TCK
      ├─ SessionStoreContract.java
      ├─ ConversationStoreContract.java
      ├─ JournalContract.java
      ├─ ClaimStoreContract.java
      ├─ ApprovalStoreContract.java
      ├─ InstructionStoreContract.java
      ├─ SnapshotStoreContract.java
      ├─ ToolOutputStoreContract.java
      └─ ToolResultCacheContract.java
```

### 12.2 Classes and responsibilities

| Class | Responsibility | Thread safety |
|---|---|---|
| `RuntimeState` | Holds all maps/logs and per-session locks | `ConcurrentHashMap` + `ReentrantLock` |
| `MemoryBudget` | Reserve/release bytes, high-watermark | `AtomicLong`/CAS |
| `MemoryStores` | Creates all adapters over a `RuntimeState` | immutable |
| `InMemoryJournal` | Append/history/sequence per aggregate | lock per `EventLog` |
| `InMemoryConversationStore` | Messages, `nextSeq`, `deleteFrom` | lock per session |
| `InMemorySessionStore` | Session info, inbox | lock per session |
| `InMemoryClaimStore` | `acquire`/`release`/`open` | `putIfAbsent` |
| `InMemoryApprovalStore` | Saved approvals per project | copy-on-write |
| `InMemoryInstructionStore` | State/entries/blobs | lock per session |
| `InMemorySessionWorkspaceStore` | Workspace/instance mapping | `ConcurrentHashMap` |
| `InMemoryCredentialStore` | Credentials (only from ENV/secret manager) | `ConcurrentHashMap` |
| `InMemorySnapshotStore` | Snapshot metadata + file contents | lock per snapshot |
| `InMemoryToolOutputStore` | Content-addressed blobs + LRU | lock + LRU |
| `InMemoryToolResultCache` | Idempotency cache | LRU |
| `InProcessEventBus` | In-process pub/sub for SSE | `CopyOnWriteArrayList` |
| `DirectSessionWake` | Direct `Coordinator.wake` | – |
| `MemoryLimitExceeded` | Typed error on budget exceedance | – |

### 12.3 Code sketches

#### `RuntimeState`

```java
public final class RuntimeState {
    final ConcurrentHashMap<SessionId, SessionInfo> sessions = new ConcurrentHashMap<>();
    final ConcurrentHashMap<SessionId, Deque<InboxEntry>> inbox = new ConcurrentHashMap<>();
    final ConcurrentHashMap<SessionId, ConversationLog> conversations = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, EventLog> journals = new ConcurrentHashMap<>();
    final ConcurrentHashMap<SessionId, Claim> claims = new ConcurrentHashMap<>();
    final ConcurrentHashMap<SessionId, ReentrantLock> locks = new ConcurrentHashMap<>();
    final ConcurrentHashMap<ProjectId, Set<SavedApproval>> approvals = new ConcurrentHashMap<>();
    final ConcurrentHashMap<SessionId, InstructionState> instructions = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, String> instructionBlobs = new ConcurrentHashMap<>();
    final ConcurrentHashMap<SessionId, WorkspaceState> workspaces = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, Credential> credentials = new ConcurrentHashMap<>();
    final ConcurrentHashMap<SnapshotId, Map<Path, byte[]>> snapshots = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, byte[]> toolOutputs = new ConcurrentHashMap<>();
    final ConcurrentHashMap<IdempotencyKey, JsonValue> toolCache = new ConcurrentHashMap<>();
    final MemoryBudget budget;

    ReentrantLock lock(SessionId id) {
        return locks.computeIfAbsent(id, k -> new ReentrantLock());
    }
}
```

> `RuntimeState` is **not** part of the ports. It is the shared backend of
> the memory adapters and stays in the `adapter.memory` package.

#### `MemoryBudget`

```java
public final class MemoryBudget {
    private final long maxBytes;
    private final AtomicLong used = new AtomicLong();

    public boolean reserve(long bytes) {
        if (bytes < 0) throw new IllegalArgumentException("bytes must not be negative");
        while (true) {
            long current = used.get();
            if (current + bytes > maxBytes) return false;
            if (used.compareAndSet(current, current + bytes)) return true;
        }
    }

    public void release(long bytes) {
        if (bytes > 0) used.addAndGet(-bytes);
    }

    public long used() { return used.get(); }
    public long max() { return maxBytes; }
    public long remaining() { return maxBytes - used.get(); }
}
```

**Reservation points:**

| Store | Reserves |
|---|---|
| `InMemoryJournal` | estimated event size (JSON + metadata) |
| `InMemoryConversationStore` | message size |
| `InMemoryToolOutputStore` | blob bytes |
| `InMemorySnapshotStore` | file bytes |
| `InMemoryToolResultCache` | entry size |
| `InMemorySessionStore` | small metadata (optional) |

On `reserve == false` → `MemoryLimitExceeded` (typed), never write half.

#### `InMemoryJournal`

```java
public final class InMemoryJournal implements Journal {
    private final RuntimeState state;
    private final Clock clock;

    public InMemoryJournal(RuntimeState state, Clock clock) {
        this.state = state;
        this.clock = clock;
    }

    @Override
    public Seq append(EventDraft draft) {
        return state.journals
                .computeIfAbsent(draft.aggregateId(), k -> new EventLog(state.budget, clock))
                .append(draft);
    }

    @Override
    public List<StoredEvent> history(String aggregateId, Seq after) {
        EventLog log = state.journals.get(aggregateId);
        return log == null ? List.of() : log.snapshot(after);
    }

    @Override
    public List<Seq> appendAll(List<EventDraft> drafts) {
        return drafts.stream().map(this::append).toList();
    }

    @Override
    public void deleteAggregate(String aggregateId) {
        EventLog removed = state.journals.remove(aggregateId);
        if (removed != null) removed.releaseBudget();
    }

    @Override
    public void deleteOlderThan(Instant cutoff) {
        // In-memory: retention only via ring buffer/eviction, no time scan.
    }
}

final class EventLog {
    private final ReentrantLock lock = new ReentrantLock();
    private final ArrayList<StoredEvent> events = new ArrayList<>();
    private final MemoryBudget budget;
    private final Clock clock;
    private long seq;

    EventLog(MemoryBudget budget, Clock clock) {
        this.budget = budget;
        this.clock = clock;
    }

    Seq append(EventDraft draft) {
        lock.lock();
        try {
            int size = estimateBytes(draft); // e.g. via EventCodec/Json
            if (!budget.reserve(size)) throw new MemoryLimitExceeded("journal");
            seq++;
            events.add(StoredEvent.from(draft.aggregateId(), Seq.of(seq), draft, clock.now()));
            return Seq.of(seq);
        } finally {
            lock.unlock();
        }
    }

    List<StoredEvent> snapshot(Seq after) {
        lock.lock();
        try {
            long from = after == null ? 0 : after.value();
            return List.copyOf(events.subList((int) Math.min(from, events.size()), events.size()));
        } finally {
            lock.unlock();
        }
    }
}
```

> **Important:** `lastSeq`/`nextSeq` are read from `seq` — not from
> `history().size()`.

#### `InMemoryClaimStore`

```java
public final class InMemoryClaimStore implements ClaimStore {
    private final RuntimeState state;

    @Override
    public Option<Claim> acquire(SessionId session, Instant at) {
        Claim fresh = new Claim(session, at, 0);
        Claim previous = state.claims.putIfAbsent(session, fresh);
        return previous == null ? Option.of(fresh) : Option.none();
    }

    @Override
    public void release(SessionId session) {
        state.claims.remove(session);
    }

    @Override
    public List<Claim> open() {
        return List.copyOf(state.claims.values());
    }
}
```

#### `InMemoryConversationStore`

```java
public final class InMemoryConversationStore implements ConversationStore {
    private final RuntimeState state;

    @Override
    public Seq nextSeq(SessionId session) {
        return Seq.of(state.conversations
                .computeIfAbsent(session, k -> new ConversationLog(state.budget))
                .next());
    }

    @Override
    public void insertWithParent(SessionId session, Seq seq, Message message,
                                 Option<MessageId> parent) {
        ConversationLog log = state.conversations
                .computeIfAbsent(session, k -> new ConversationLog(state.budget));
        log.append(seq, message, parent);
    }

    @Override
    public List<Message> messages(SessionId session, Seq after) {
        ConversationLog log = state.conversations.get(session);
        return log == null ? List.of() : log.snapshot(after);
    }

    @Override
    public void deleteFrom(SessionId session, Seq seq) {
        ConversationLog log = state.conversations.get(session);
        if (log != null) log.truncate(seq);
    }
}
```

#### `InMemoryToolOutputStore` (content-addressed + LRU)

```java
public final class InMemoryToolOutputStore implements ToolOutputStore {
    private final RuntimeState state;
    private final int maxEntries;
    private final Map<String, byte[]> blobs =
            new LinkedHashMap<>(16, 0.75f, true);      // hash → bytes
    private final Map<String, ArtifactRef> refs = new HashMap<>();

    public InMemoryToolOutputStore(RuntimeState state, int maxEntries) {
        this.state = state;
        this.maxEntries = maxEntries;
    }

    @Override
    public synchronized ArtifactRef save(SessionId session, String suffix, byte[] bytes) {
        if (!state.budget.reserve(bytes.length)) throw new MemoryLimitExceeded("tool-output");
        String id = "art_" + suffix;
        String hash = sha256(bytes);
        ArtifactRef ref = new ArtifactRef(session, id, "application/octet-stream",
                hash, bytes.length);
        blobs.put(hash, bytes);
        refs.put(id, ref);
        evictIfNeeded();
        return ref;
    }

    @Override
    public synchronized Option<ArtifactRef> find(SessionId session, String id) {
        ArtifactRef ref = refs.get(id);
        return ref != null && ref.session().equals(session)
                ? Option.of(ref) : Option.none();
    }

    @Override
    public synchronized byte[] load(SessionId session, String id) {
        ArtifactRef ref = refs.get(id);
        if (ref == null || !ref.session().equals(session)) return null;
        return blobs.get(ref.sha256());
    }

    @Override
    public synchronized void sweep(Instant olderThan) {
        // In-memory: retention via LRU/eviction, no time scan.
    }

    private void evictIfNeeded() {
        while (refs.size() > maxEntries) {
            Iterator<Map.Entry<String, ArtifactRef>> it = refs.entrySet().iterator();
            ArtifactRef eldest = it.next().getValue();
            it.remove();
            blobs.remove(eldest.sha256());
            state.budget.release(eldest.size());
        }
    }
}
```

#### `DirectSessionWake`

```java
public final class DirectSessionWake implements SessionWake {
    private final Coordinator coordinator;

    @Override
    public void wake(SessionId session) {
        coordinator.wake(session, ExecutionScope.INPUT);
    }
}
```

### 12.4 Commit and locking implementation

**Goal:** A step is atomic; readers never see a half-state.

```java
final class SessionMutex {
    private final ReentrantLock lock = new ReentrantLock();

    <T> T withLock(Supplier<T> action) {
        lock.lock();
        try { return action.get(); }
        finally { lock.unlock(); }
    }
}
```

**Step buffer:**

```java
final class StepBuffer {
    final List<EventDraft> events = new ArrayList<>();
    final List<Message> messages = new ArrayList<>();
    final List<ToolOutcome> outcomes = new ArrayList<>();

    void commit(RuntimeState state, SessionId session) {
        state.lock(session).lock();
        try {
            for (EventDraft event : events) state.journals...append(event);
            for (Message message : messages) state.conversations...append(message);
            state.sessions.put(session, updatedSession);
        } finally {
            state.lock(session).unlock();
        }
    }
}
```

**Rules:**

1. Tool calls run **outside** the session lock.
2. Only the commit (events + projections) runs under the lock.
3. Readers receive `List.copyOf`/`Map.copyOf`.
4. Sequences are incremented **under the same lock** as the append.
5. No `synchronized` around I/O (X-4).

### 12.5 Eviction and retention

| Category | Strategy |
|---|---|
| **Finished sessions** | LRU by `finishedAt`, only when `state == IDLE` |
| **Journal** | Ring buffer per aggregate (max N events); oldest first |
| **Conversation** | Stays complete until session eviction; compaction reduces |
| **Tool outputs** | LRU over `LinkedHashMap` (access order) |
| **Snapshots** | LRU or fully disabled (`engine.memory.snapshots=false`) |
| **ToolResultCache** | LRU with cap |
| **EventBus subscribers** | `CopyOnWriteArrayList`, no eviction |

**Eviction event:** `SessionEvicted { session, at, reason }` for UI/audit.
Running sessions are **never** evicted.

### 12.6 Wiring

#### `StorageKind` and `Stores`

```java
public enum StorageKind { MEMORY, SQLITE, POSTGRES }

public record Stores(
        SessionStore sessions,
        ConversationStore conversation,
        Journal journal,
        ClaimStore claims,
        ApprovalStore approvals,
        InstructionStore instructions,
        SessionWorkspaceStore workspaces,
        CredentialStore credentials,
        SnapshotStore snapshots,
        ToolOutputStore toolOutputs,
        ToolResultCache toolCache) {}
```

#### `StorageFactory`

```java
public final class StorageFactory {
    public static Stores create(StorageKind kind, RuntimeState memory,
                                DataSource dataSource) {
        return switch (kind) {
            case MEMORY -> MemoryStores.create(memory);
            case SQLITE -> SqliteStores.create(dataSource);
            case POSTGRES -> SqlStores.create(dataSource);
        };
    }
}
```

#### Quarkus producer (optional)

```java
@ApplicationScoped
public class StorageProducers {
    @Produces @Singleton
    Stores stores(@ConfigProperty(name = "engine.storage", defaultValue = "postgres") String kind,
                  RuntimeState memory, DataSource dataSource) {
        return StorageFactory.create(StorageKind.from(kind), memory, dataSource);
    }
}
```

**Rule:** The only `switch` over the storage type lives in
`StorageFactory`. `Engine`, `Coordinator`, `Step` and all runtime classes
remain unchanged.

### 12.7 Build options

#### Option A – Runtime switch (simplest path)

One artifact contains all adapters; `engine.storage` decides at runtime.

```properties
engine.storage=memory
```

| Advantage | Disadvantage |
|---|---|
| one build, one image | all adapters + DB extensions in the image |
| fast switch via config | larger native image |
| ideal for development/tests | – |

#### Option B – Maven profile `storage-memory`

Lean build without DB extensions. In `quarkus/pom.xml`:

```xml
<profile>
  <id>storage-memory</id>
  <properties>
    <quarkus.datasource.devservices.enabled>false</quarkus.datasource.devservices.enabled>
    <quarkus.flyway.enabled>false</quarkus.flyway.enabled>
    <engine.storage>memory</engine.storage>
  </properties>
</profile>
```

Additionally the DB extensions (`quarkus-jdbc-postgresql`,
`quarkus-flyway`, possibly `quarkus-agroal`) must be removed from the
dependencies in this profile or provided via a separate module.
`DatabaseMigration` gets a profile guard:

```java
@ApplicationScoped
@IfBuildProfile("!storage-memory")
public class DatabaseMigration { ... }
```

Build:

```bash
mvn -pl quarkus -am package -Pstorage-memory -DskipTests
mvn -pl quarkus -am package -Pstorage-memory -DskipTests \
    -Dquarkus.package.type=native
```

#### Option C – Separate module `qoc-memory` (lean, but refactor)

A separate runnable module containing only `engine` + the HTTP skin (without
DB extensions). For this the HTTP skin must be extracted from `quarkus/`
into a reusable module. Effort: medium–large; worthwhile when a really small
native image is needed.

```
qoc/
├─ engine/
├─ http-skin/            # extracted from quarkus/ (without DB)
├─ quarkus/              # production: postgres/sqlite
└─ quarkus-memory/       # memory: http-skin + engine + memory adapters
```

#### Option D – Quarkus build profile

```java
@ApplicationScoped
@IfBuildProfile("memory")
public class MemoryStorageProducers { ... }

@ApplicationScoped
@IfBuildProfile("!memory")
public class JdbcStorageProducers { ... }
```

Build with `-Dquarkus.profile=memory`. Simple, but the DB extensions
remain in the image unless excluded via dependency.

#### Comparison

| Option | Effort | Image size | Switch | Recommendation |
|---|---|---|---|---|
| A Runtime switch | small | large | at runtime | ✅ Start |
| B Maven profile | medium | medium | build | ✅ for production |
| C Separate module | large | small | build | later |
| D Quarkus profile | small–medium | medium | build | ✅ supplement |

### 12.8 Configuration matrix

| Property | Memory | SQLite | Postgres |
|---|---|---|---|
| `engine.storage` | `memory` | `sqlite` | `postgres` |
| `engine.db.kind` | – (ignored) | `sqlite` | `postgresql` |
| `engine.recovery.enabled` | `false` | `true` | `true` |
| `quarkus.datasource.*` | not needed | SQLite URL | Neon/Postgres |
| `quarkus.flyway.enabled` | `false` | `true` | `true` |
| `engine.memory.max-bytes` | set | – | – |
| `engine.memory.max-sessions` | set | – | – |
| `engine.memory.max-tool-output-bytes` | set | – | – |
| `engine.memory.snapshots` | `false` (default) | `true` | `true` |

**Startup guard:**

```java
if (kind == MEMORY && dataSourcePresent) {
    LOG.warn("engine.storage=memory ignores the configured DataSource");
}
if (kind == MEMORY && recoveryEnabled) {
    throw new IllegalStateException("Recovery is not available in memory mode");
}
```

### 12.9 Tests and contract tests (TCK)

**Goal:** Same semantics for all adapters.

```java
abstract class SessionStoreContract {
    abstract SessionStore store();

    @Test void putAndRead() { ... }
    @Test void listReturnsSnapshot() { ... }
    @Test void deleteRemovesSession() { ... }
}

class InMemorySessionStoreTest extends SessionStoreContract {
    private final RuntimeState state = new RuntimeState(new MemoryBudget(1 << 20));
    @Override SessionStore store() { return new InMemorySessionStore(state); }
}

class SqliteSessionStoreTest extends SessionStoreContract { ... }
class SqlSessionStoreTest extends SessionStoreContract { ... }
```

**Test matrix:**

| Test type | Memory | SQLite | Postgres |
|---|---|---|---|
| Unit/contract | ✅ | ✅ | ✅ |
| Quarkus integration | `@TestProfile(MemoryProfile)` | SQLite profile | Postgres/Testcontainers |
| E2E (prompt → tools) | ✅ (fake provider) | ✅ | ✅ |
| Restart/recovery | ❌ (not defined) | ✅ | ✅ |
| Load/eviction | ✅ | – | – |

**CI:** Matrix job per storage kind; same test code, different factory.

### 12.10 Migration steps (concrete)

1. **Introduce TCK** (tests only, no production change).
2. **Create `StorageKind`/`Stores`/`StorageFactory`** in the `engine` module.
3. **Implement `RuntimeState` + `MemoryBudget`**.
4. **Implement memory adapters** port by port, switch TCK green.
5. **Switch `Engine` wiring** from `if (sqlite)` to `StorageFactory`.
6. **Make `DatabaseMigration`** deactivatable via profile/config.
7. **Extend `application.properties`** with `engine.storage` and memory limits.
8. **Add startup guard** and health output (`storage: memory`).
9. **Maven profile `storage-memory`** (optional, for lean builds).
10. **Load tests + eviction tests**.
11. **Update docs** (`engineering/storage.md`, `engineering/storage.md`).

### 12.11 Risks and mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Unbounded growth | OOM | `MemoryBudget` + eviction + backpressure |
| `ConcurrentHashMap` race | inconsistent reads | Per-session lock + immutable snapshots |
| Blocking under lock | pinning/deadlock | I/O outside the lock (X-4) |
| Quarkus datasource starts anyway | startup failure | profile without DB extensions / config guard |
| Native image size | large | Maven profile or separate module |
| Recovery accidentally enabled | inconsistency | startup guard, `engine.recovery.enabled=false` |
| Duplicate external side effects | data errors | `ToolResultCache` + idempotency key |
| Eviction of running sessions | data loss | eviction only for `IDLE`/`FINISHED` |

## 13. Example: a session in memory

```java
// pseudocode
var state = new RuntimeState(new MemoryBudget(1L << 30));
var sessions = new InMemorySessionStore(state);
var journal  = new InMemoryJournal(state);
var convo    = new InMemoryConversationStore(state);
var claims   = new InMemoryClaimStore(state);

var coordinator = new Coordinator(claims, journal, systemClock,
        (session, execution, scope) -> runner.run(session, execution, scope));

// Prompt
var session = sessions.create(/* location, agent, ... */);
convo.insert(session, convo.nextSeq(session), userMessage);
journal.append(new EventDraft(session.value(), 1,
        new SessionEvent.InboxEnqueued(/* ... */)));
coordinator.wake(session, ExecutionScope.INPUT);

// Everything stays on the heap. No restart. No DB.
```

## 14. Comparison with existing modes

| Aspect | Memory | SQLite | PostgreSQL |
|---|---|---|---|
| Latency | minimal | low | network |
| Persistence | ❌ | ✅ (file) | ✅ |
| Multi-node | ❌ | ❌ | ✅ |
| Backup | ❌ | file/WAL | DB backup |
| Operational effort | minimal | low | medium |
| Suitable for | tests, local, ephemeral | single-node | multi-node |

## 15. Open questions

1. Should the memory runtime be its own **profile** (`engine.storage=memory`)
   or just a test setup?
2. How aggressive should **eviction** of finished sessions be?
3. Should **snapshots** be offered in-memory at all or rejected by
   default?
4. Is a **debug dump** on shutdown needed?
5. Should a **hybrid** (memory + optional FS spill for large blobs) be
   provided?

## 16. References (code)

| Topic | Path |
|---|---|
| Storage ports | `qoc/engine/src/main/java/de/augmentia/oc/engine/core/port/store/` |
| Runtime ports | `qoc/engine/src/main/java/de/augmentia/oc/engine/core/port/runtime/` |
| Human ports | `qoc/engine/src/main/java/de/augmentia/oc/engine/core/port/human/` |
| World ports | `qoc/engine/src/main/java/de/augmentia/oc/engine/core/port/world/` |
| Coordinator | `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/execution/Coordinator.java` |
| ExecutionRunner | `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/execution/ExecutionRunner.java` |
| Step | `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/step/Step.java` |
| BackgroundTasks | `qoc/engine/src/main/java/de/augmentia/oc/engine/runtime/tool/subagent/BackgroundTasks.java` |
| SQLite adapter (model) | `qoc/engine/src/main/java/de/augmentia/oc/engine/adapter/sqlite/` |
| Engine wiring | `qoc/quarkus/src/main/java/de/augmentia/oc/engine/http/Engine.java` |
| Storage analysis | [`engineering/storage.md`](./storage.md) |
| Core description | [`engineering/core.md`](./core.md) |
| Async/heartbeat | [`engineering/resilience.md`](./resilience.md) |
## Unified-Storage

# Unified Storage Configuration

> **Status:** 2026-11-14
> **Scope:** `qoc/` — Java 21 / Quarkus 3.40

## 1. Core Principle: `engine.storage` Controls Everything

A single switch determines the backend for all **data** surfaces:

```properties
engine.storage=memory   # or: file, sqlite, postgres
```

| `engine.storage` | Engine Runtime | Workflows | Agents | MCP Servers | QOC Agents |
|---|---|---|---|---|---|
| `memory` | In-Memory (ephemeral) | In-Memory | In-Memory | Runtime Registry (ephemeral) | Import from MD → Memory |
| `file` | In-Memory (ephemeral) | File (JSON) | File (JSON) | File (JSON) | File (MD) |
| `sqlite` | SQLite DB | SQLite DB | SQLite DB | File (JSON) | Import → SQLite |
| `postgres` | Postgres DB | Postgres DB | Postgres DB | File (JSON) | Import → Postgres |

### Why the Runtime Stays In-Memory under `file`

The Engine Runtime (sessions, journal, snapshots, tool outputs) has no
file backend. Under `engine.storage=file`, the runtime is treated like
`memory` (no datasource, no crash recovery). Workflows, agents and
MCP servers use files.

## 2. Configuration vs. Data

| Surface | Type | Backend | Rationale |
|---|---|---|---|
| `EngineConfig` (provider, model, permissions, agent defaults) | Configuration | File (JSON/properties) | Configuration ≠ data |
| `application.properties` | Configuration | File | Quarkus standard |
| QOC Agents (Markdown) | Templates | File (MD) | Templates, not runtime data |
| MCP Server Defaults (config) | Configuration | File (JSON) | Initial server list |
| Engine Runtime | Data | Memory/DB | Sessions, journal |
| Workflow Definitions | Data | Memory/File/DB | User data |
| Agent Definitions (SSOT) | Data | Memory/File/DB | User data |
| MCP Servers (UI-registered) | Data | File (JSON) | Runtime registrations |

## 3. Override Options

`engine.workflow.storage` and `engine.agent.storage` can override the
default (`auto` follows `engine.storage`):

```properties
engine.storage=postgres
engine.workflow.storage=file      # Workflows in files, runtime in DB
engine.agent.storage=memory      # Agents in-memory (ephemeral)
```

## 4. File-First, DB-Override

At startup, files are loaded **first**, DB data takes **precedence**:

- **Agents:** `WorkflowRecovery.importQocAgents()` imports config and
  Markdown agents into the agent store, but only when
  `store.get(id) == null` (DB data is not overwritten).
- **Workflows:** `WorkflowRecovery.importFileWorkflows()` scans
  `wf-data/` for `*.json` files and imports missing workflows (DB
  takes precedence).
- **MCP Servers:** `McpRegistry.setup()` loads persisted servers from
  `mcp-servers.json` (UI-registered servers survive restarts).

## 5. MCP Servers

### Configuration (File)

In `settings.json` or via environment variables:

```json
{
  "mcp": {
    "test": { "url": "/api/test/mcp" },
    "firecrawl": { "url": "https://mcp.firecrawl.dev/v2/mcp" }
  }
}
```

Relative URLs (`/api/test/mcp`) are resolved to the port automatically:
`http://localhost:<port>/api/test/mcp`. No port specification needed.

### Runtime Registration (UI/REST)

```bash
# Add
curl -X POST http://localhost:8080/api/mcp-client/servers \
  -H "Content-Type: application/json" \
  -d '{"name":"test","type":"remote","url":"/api/test/mcp"}'

# Delete
curl -X DELETE http://localhost:8080/api/mcp-client/servers/test
```

UI: `/workflow/mcp-servers` — Add/Remove/Reload with status display.

Persistence: registered servers are stored in `./mcp-servers.json`
and loaded on the next start.

## 6. Agent Permissions (RBAC)

### Config (settings.json / application.properties)

```json
{
  "agents": [{
    "name": "my-agent",
    "rolesAllowed": ["admin", "editor"],
    ...
  }]
}
```

### Defaults (`normalizeRoles`)

| Agent Name | Default `rolesAllowed` |
|---|---|
| `build`, `plan` | `["*"]` (all) |
| Others | `["admin"]` (admin only) |

### Markdown Frontmatter (QOC Agents)

```yaml
---
name: my-agent
rolesAllowed: [admin, editor]
---
```

`QocAgentConverter` transfers `rolesAllowed` into the agent store.

### Workflow Runner Check

`DefaultNodeDispatcher.agentAllowed()`:
- `*` in `rolesAllowed` → everyone allowed
- Empty list → owner + admin only
- Admin principal → always allowed

## 7. Environment Variables

| Variable | Default | Effect |
|---|---|---|
| `ENGINE_STORAGE` | `postgres` | memory / file / sqlite / postgres |
| `ENGINE_DB_KIND` | `postgresql` | sqlite / postgresql |
| `ENGINE_WORKFLOW_STORAGE` | `auto` | auto / memory / file / sqlite / postgres |
| `ENGINE_WORKFLOW_STORAGE_DIR` | `./wf-data` | Directory for workflow JSON files |
| `ENGINE_AGENT_STORAGE` | `auto` | auto / memory / file / sqlite / postgres |
| `QOC_MCP_SERVERS_FILE` | `./mcp-servers.json` | Persistence file for MCP servers |

## 8. Open Items

- **MCP Server DB persistence:** Currently JSON file. DB mode could use
  an `mcp_server` table (Migration V12). *(Open — JSON file is the
  documented design; DB persistence would be an enhancement.)*
- **RBAC least-privilege default as config key:** ✅ Implemented via
  `engine.agent.default-roles` (Default: `admin`). Hardcoded fallback for
  `build`/`plan` remains `*`.
- **Real file journal for runtime:** In `file` mode the runtime is
  in-memory (no crash recovery). A file journal would be desirable for
  offline use. *(Open — complex, requires file journal implementation.)*
- **Better configuration option:** UI-based configuration for agents,
  permissions and MCP servers (currently only JSON/Properties). *(Open —
  large scope, requires extensive UI work.)*

## Storage-alternative

# Storage Alternatives per Port

> **Purpose:** Evaluation of QOC storage ports for resilient execution,
> comparison with the original OpenCode implementation (`oc/`), and
> recommendations for DB reduction or alternative storage media.
>
> **Status:** 2026-11-09
>
> **Sources:** QOC `engine` module; OC reference checkout `oc/` (analyzed
> read-only). In case of contradictions, the QOC spec under
> [`spec/`](../spec/README.md) applies.

## 1. Questions

1. Which ports are most important for **resilient execution** (crash recovery,
   exactly one execution per session, no lost side-effects)?
2. How does the **original OC implementation** handle these ports?
3. Which **storage alternatives** exist per port – in particular for
   reducing database usage?

## 2. Evaluation Criteria

| Criterion | Question |
|---|---|
| **Durability** | Must state be durable before a side-effect? |
| **Frequency** | How often is it read/written (per step, per event)? |
| **Volume** | Small metadata or large blobs? |
| **Consistency** | Are transactions, unique constraints, atomic updates needed? |
| **Multi-Node** | Must the store be shared by multiple instances? |
| **Recoverability** | Can state be derived from other state? |

**Prioritization:**

- **P0** – must be durable before the side-effect (Claim, Journal, History,
  Session).
- **P1** – must survive a restart (Approvals, Instructions,
  Workspace assignment, Credentials).
- **P2** – may be lost or recomputed (Snapshots,
  Tool outputs, Caches).

## 3. QOC ↔ Original-OC Comparison

### 3.1 Storage Architecture of Original OC

The original OC uses **a single embedded SQLite database** with
WAL mode – no network DB:

| Aspect | Original OC | Reference |
|---|---|---|
| DB Engine | SQLite (`bun:sqlite`, `node:sqlite`, workerd) | `packages/core/src/database/sqlite.bun.ts:87` |
| WAL | `PRAGMA journal_mode = WAL` (Default) | `sqlite.bun.ts:93` |
| DB Path | `$XDG_DATA_HOME/opencode/opencode.db` (Default `~/.local/share/opencode/opencode.db`) | `packages/util/src/global-roots.ts:5`, `packages/cli/src/database-path.ts:10`, `database.ts:76` |
| File permissions | `chmod 0600` for DB, `-wal`, `-shm` | `database.ts:85-97` |
| Migrations | Drizzle migrations, numbered | `packages/core/src/database/migration/` |

**Tables (excerpt):**

| Table | Purpose | Reference |
|---|---|---|
| `session_v2` | Session metadata, claim (`time_suspended`), `resume_attempts`, cost/tokens | `session/sql.ts:22` |
| `session_message` | visible history, `seq`, JSON `data` | `session/sql.ts:79` |
| `session_pending` | not-yet-promoted inputs | `session/sql.ts:100` |
| `session_inbox` | unconsumed work (Steer/Queue/Control) | `session/sql.ts:125` |
| `instruction_entry` | Instruction entries per session | `session/sql.ts:147` |
| `instruction_blob` | content-addressed instruction blobs | `session/sql.ts:162` |
| `instruction_state` | epoch/basis per session | `session/sql.ts:167` |
| `event_sequence` | sequence per aggregate (`aggregate_id`, `seq`, `owner_id`) | `event/sql.ts:4` |
| `event` | durable event log, JSON `data` | `event/sql.ts:10` |
| `kv` | generic key-value store | `kv/sql.ts:5` |
| `credential` | credentials (JSON `value`, **unencrypted**) | `credential/sql.ts:5` |
| `permission` | stored approvals (project/action/resource) | `permission/sql.ts:7` |
| `account` | account tokens (access/refresh, **unencrypted**) | `account/sql.ts:5` |
| `project`, `workspace`, `worktree` | project/workspace metadata | `project/sql.ts:12`, `workspace/sql.ts:5`, `worktree/sql.ts:6` |

**Not in the DB:**

| Data type | Original OC | Reference |
|---|---|---|
| **Tool outputs** | Filesystem: `$DATA/tool-output/`, 7-day retention, inline limit 2,000 lines / 50 KiB | `tool-output.ts:13-16`, `:57` |
| **Snapshots** | Git objects (tree IDs, temporary index, pack files) | `git.ts:45-51` |
| **Config/Agents/Skills** | Files (`opencode.json`, `AGENTS.md`, skills) | – |

**Key findings from OC:**

1. **`event_sequence` instead of `history().size()`**: OC keeps a sequence
   row per aggregate and updates it with `max(seq, ?)` – no full scan.
   (`packages/core/src/bus.ts:414-427`)
2. **Events are the source, projections are the read model**: Durable events
   are kept minimal; projectors produce `session_message` &
   co. (`bus.ts:400-440`, AGENTS.md "Session Core").
3. **Large data does not belong in the DB**: Tool outputs on the FS, snapshots
   in Git.
4. **Claims are a DB field**: `session_v2.time_suspended` with
   null guard; release resets `resume_attempts`
   (`session/store.ts:208-231`).
5. **Credentials are unencrypted** in the DB (only file permissions 0600) –
   a security/hardening point QOC should not copy.

### 3.2 Port Comparison at a Glance

| QOC Port | QOC currently | Original OC | OC Storage |
|---|---|---|---|
| `ClaimStore` | `SqlClaims` / `SqliteClaims` | `SessionStore.claim/release/countResume` | SQLite `session_v2.time_suspended` |
| `Journal` | `SqlJournal` / `SqliteJournal` | `bus.ts` + `EventTable`/`EventSequenceTable` | SQLite (WAL) |
| `ConversationStore` | `SqlConversation` / `SqliteConversation` | `SessionMessageTable` | SQLite |
| `SessionStore`/`SessionReader` | `SqlSessions` / `SqliteSessions` | `SessionTable`, `SessionPendingTable`, `SessionInboxTable` | SQLite |
| `ApprovalStore` | `SqlApprovals` / `SqliteApprovals` | `PermissionTable` | SQLite |
| `InstructionStore` | `SqlInstructions` / `SqliteInstructions` | `InstructionEntry/Blob/StateTable` | SQLite |
| `SessionWorkspaceStore` | (SQL/SQLite) | `workspace`, `worktree`, `session_v2.workspace_id` | SQLite |
| `CredentialStore` | `SqlCredentials` / `SqliteCredentials` | `CredentialTable` | SQLite (JSON, unencrypted) |
| `SnapshotStore` | `SqlSnapshots` / `SqliteSnapshots` – **Blobs in DB** (`snapshot_file.content`) | Git snapshots | Git objects on FS |
| `ToolOutputStore` | `SqlToolOutput` / `SqliteToolOutput` – **BLOBs in DB** (`tool_output.content`) | `tool-output.ts` | Filesystem |
| `ToolResultCache` | `SqlToolResultCache` / `SqliteToolResultCache` | **no dedicated port** | – |
| `Clock`, `SessionWake` | System / Coordinator | Process-local | – |

> **QOC specialty:** There are already complete **SQLite adapters**
> for all store ports (`engine/adapter/sqlite/`), switchable via
> `engine.db.kind=sqlite`. SQLite runs with WAL, `busy_timeout=5000` and
> `foreign_keys=ON` (`adapter/sqlite/Sqlite.java:138-140`,
> `DatabaseMigration.java:44-45`).

## 4. Ports by Resilience Priority

### P0 – critical (must be durable before side-effect)

| Port | Rationale |
|---|---|
| `ClaimStore` | Prevents parallel executions; recovery after crash. Wrong ⇒ duplicate side-effects or lost sessions. |
| `Journal` | Write-ahead log for `ExecutionStarted`, `ToolCalled`, `ToolSuccess`, terminal events (G-03/G-04). |
| `ConversationStore` | History across steps; without it no resume. |
| `SessionStore`/`SessionReader` | Session identity, agent, location, inbox. |

### P1 – important (must survive restart)

| Port | Rationale |
|---|---|
| `ApprovalStore` | "Permanent allow" must survive restart. |
| `InstructionStore` | Instruction basis/epoch for reproducibility. |
| `SessionWorkspaceStore` | Workspace/instance assignment, orphan detection. |
| `CredentialStore` | Secrets; security over performance. |

### P2 – non-critical (derivable/replaceable)

| Port | Rationale |
|---|---|
| `SnapshotStore` | File snapshots; can live on FS/object storage. |
| `ToolOutputStore` | Large blobs; FS/object storage. |
| `ToolResultCache` | Pure cache; in-memory suffices. |

## 5. Alternatives per Port

### 5.1 `ClaimStore`

| Aspect | Value |
|---|---|
| Access | 1× `acquire` + 1× `release` per execution; `open()` at startup |
| Requirement | atomic, unique constraint, lease/TTL, multi-node capable |

| Alternative | Suitability | Note |
|---|---|---|
| **SQLite** (WAL) | ✅✅ | QOC adapter available; single-node; transactional |
| **PostgreSQL** (current) | ✅ | multi-node; network latency |
| **Redis** `SET NX PX` + AOF | ✅ | multi-node; AOF `everysec` may lose 1 s |
| **File lock** (atomic `create`/`rename` + `fsync`) | ✅ | single-node; no DB |
| **etcd/Consul** lease + CAS | ✅ | multi-node, strongly consistent; operational effort |

**Recommendation:** Single-node: SQLite or file lock. Multi-node: Redis/etcd.
Write claim durable **before** `ExecutionStarted`.

### 5.2 `Journal`

| Aspect | Value |
|---|---|
| Access | Append per event (sometimes batches); `history()` reads history |
| Requirement | append-only, monotonic sequence, `fsync` policy, retention |

| Alternative | Suitability | Note |
|---|---|---|
| **SQLite** (WAL) | ✅✅ | QOC adapter available; `event` + `event_sequence` like OC |
| **PostgreSQL** (current) | ✅ | multi-node; expensive for full scans |
| **Append-only JSONL/NDJSON** + rotation + `fsync` | ✅✅ | very cheap, ideal single-node; replay in memory |
| **Kafka / NATS JetStream** | ✅ | multi-node, ordered per partition |
| **S3/GCS** | ✅ | cold archive; not hot path |

**Hotspot in QOC:** `journal.history(id, Seq.zero()).size()` is called
**8×** per prompt in `Engine.java`. Every call loads the complete
event history. OC solves this via `event_sequence` (`bus.ts:414-427`).

**Recommendation:** Add `Journal.lastSeq(session)`/`nextSeq(session)`
(or an `event_sequence` table like OC). Keep `history()` only for replay/projection.

### 5.3 `ConversationStore`

| Aspect | Value |
|---|---|
| Access | `nextSeq` (`max(seq)+1`) per message; `insert` per message; `messages()` per step |
| Requirement | ordering, parent links, `deleteFrom` (revert/fork) |

| Alternative | Suitability | Note |
|---|---|---|
| **SQLite** (WAL) | ✅✅ | QOC adapter available; OC uses exactly this |
| **PostgreSQL** (current) | ✅ | multi-node |
| **Append log + snapshot** | ✅ | minimal; rebuild from journal |
| **Cassandra/DynamoDB** (partition = session) | ✅ | multi-node, high write load |
| **Object store** (cold history) | ✅ | cheap; no fast range reads |

**Recommendation:** Journal as source, Conversation as **projection**
materialized. Derive `nextSeq` from `Journal.lastSeq` (like OC
`event_sequence`), instead of scanning `max(seq)` per insert.

### 5.4 `SessionStore` / `SessionReader`

| Alternative | Suitability | Note |
|---|---|---|
| **SQLite** | ✅✅ | QOC adapter; single-node |
| **PostgreSQL** (current) | ✅ | multi-node |
| **JSON file + in-memory index** | ✅ | very small, single-node |
| **Redis hash** | ✅ | fast; configure persistence |

**Recommendation:** Single-node SQLite; inbox could live in the journal
(event sourcing), then `SessionStore` is only a read model.

### 5.5 `ApprovalStore`

| Alternative | Suitability |
|---|---|
| **SQLite** | ✅✅ (QOC adapter) |
| **Append-only file** | ✅ |
| **Redis** | ✅ (configure persistence) |
| **PostgreSQL** (current) | ✅ |

**Recommendation:** SQLite/file; volume is small, restart persistence matters.

### 5.6 `InstructionStore`

| Alternative | Suitability |
|---|---|
| **SQLite** | ✅✅ (QOC adapter; OC uses `instruction_*`) |
| **Filesystem + in-memory cache** | ✅✅ (content-addressed) |
| **Object store** (versioned blobs) | ✅ |
| **PostgreSQL** (current) | ⚠️ expensive for read-mostly |

**Recommendation:** Blobs content-addressed on the FS (`sha256`), state/epoch in
the journal or SQLite. No DB blob store needed.

### 5.7 `SessionWorkspaceStore`

| Alternative | Suitability |
|---|---|
| **SQLite** | ✅✅ |
| **JSON file per session** | ✅ |
| **Redis** | ✅ (ephemeral) |

**Recommendation:** SQLite/file; data is small and mostly derivable.

### 5.8 `CredentialStore`

| Alternative | Suitability | Note |
|---|---|---|
| **Vault / AWS/GCP Secret Manager** | ✅✅ | best security |
| **OS keyring** | ✅ | local |
| **Encrypted file** (age/GPG) | ✅ | simple |
| **SQLite with encryption** | ✅ | e.g. SQLCipher |
| **PostgreSQL** (current) | ⚠️ | check encryption |

> **OC comparison:** OC stores credentials and account tokens
> **unencrypted** as JSON in SQLite (`credential/sql.ts:5`,
> `account/sql.ts:5`); protected only by `chmod 0600` on the DB file.
> This is an anti-pattern QOC should not adopt.

### 5.9 `SnapshotStore`

| Alternative | Suitability | Note |
|---|---|---|
| **Git objects** (like OC) | ✅✅ | `git.ts:45-51`; diffable, packable, space-efficient |
| **Content-addressed FS** (sha256) | ✅✅ | simple, deduplicated |
| **S3/GCS** | ✅ | scaling/retention |
| **DB BLOBs** (current in QOC) | ❌ | bloats DB, expensive backups |

**Recommendation:** Take file contents out of the DB; keep metadata (snapshot ID,
paths, hashes) in SQLite, contents in Git/FS/object store. OC is the model here.

### 5.10 `ToolOutputStore`

| Alternative | Suitability | Note |
|---|---|---|
| **Filesystem** (`$DATA/tool-output/`) | ✅✅ | OC model: 7-day retention, 2,000 lines/50 KiB inline |
| **Content-addressed FS** | ✅✅ | dedupe |
| **S3/GCS** | ✅ | scaling |
| **DB BLOBs** (current in QOC) | ❌ | avoid |

**Recommendation:** Like OC: large outputs as files, only `ArtifactRef`
(metadata) in the DB.

### 5.11 `ToolResultCache`

| Alternative | Suitability |
|---|---|
| **In-memory LRU** (Caffeine) | ✅✅ |
| **Disk cache** | ✅ |
| **Redis** | ✅ (multi-node) |
| **DB** (current) | ⚠️ |

**Recommendation:** In-memory LRU; the cache may be empty after restart.
OC has no dedicated port for this – QOC can keep it as a pure
performance optimization.

## 6. Target Architecture (Hybrid Storage)

| Data type | Recommended storage | Priority |
|---|---|---|
| Claims | SQLite/file lock (single-node) or Redis/etcd (multi-node) | P0 |
| Journal/Events | SQLite WAL (like OC) or append log (single-node); Kafka (multi-node) | P0 |
| Conversation | SQLite (projection from journal) | P0 |
| Session/Inbox | SQLite | P0 |
| Approvals | SQLite/file | P1 |
| Instructions | FS + memory cache; state in SQLite/journal | P1 |
| Workspace assignment | SQLite/file | P1 |
| Credentials | Secret manager / encrypted file | P1 |
| Snapshots | Git objects or content-addressed FS | P2 |
| Tool outputs | Filesystem (retention) or object store | P2 |
| ToolResultCache | In-memory LRU | P2 |

**Guideline:** The DB stays for **small, consistency-critical metadata**.
Large blobs and derivable read models leave the DB.

## 7. Concrete Measures for QOC

### Phase 1 – Immediate (no architecture change)

1. **Test SQLite instead of Neon/Postgres:** `engine.db.kind=sqlite`,
   own `ENGINE_DATASOURCE_URL=jdbc:sqlite:/data/qoc.db`.
   Adapters are available; WAL is active. Result: no
   network round-trips, lower latency, lower DB cost.
2. **Eliminate `history().size()`:** `Journal.lastSeq(session)` or
   `nextSeq(session)` as a port method; replace the 8 calls in `Engine.java`.
   Alternatively an `event_sequence` table like OC.
3. **Check `Dialect`/SQL adjustments:** The SQLite adapters exist,
   but migrations, JSON functions and `max(seq)` must run on SQLite
   (Flyway location `db/migration-sqlite`).

### Phase 2 – DB Relief

4. **Snapshots out of the DB:** replace `snapshot_file.content` with
   content-addressed FS or Git; DB only metadata.
5. **Tool outputs out of the DB:** `tool_output.content` to FS
   (`$DATA/tool-output/`), retention and truncation like OC.
6. **ToolResultCache in memory:** Caffeine/LRU instead of DB table.

### Phase 3 – Sharpen Event Sourcing

7. **Journal as single source of truth**, Conversation as projection.
   One append per event instead of journal + conversation + session update.
8. **Update projections asynchronously**; the model reads from the
   materialized read model.
9. **Idempotency:** `IdempotencyKey` for tool side-effects; at-least-once
   recovery remains, tools must be idempotent.

### Phase 4 – Multi-Node (optional)

10. Claims → Redis/etcd with lease; Journal → Kafka/NATS; Conversation →
    partitioned DB. Only then do you leave SQLite.

## 8. Risks and Trade-offs

| Topic | Risk | Mitigation |
|---|---|---|
| SQLite single-writer | Write conflicts with many sessions | WAL, `busy_timeout`, one writer per DB; serialize sessions |
| Backup | SQLite file + WAL | Litestream/`sqlite3 .backup`, regular snapshots |
| Crash safety | `fsync` policy | Claim/journal with `synchronous=FULL` or group commit |
| Native image | SQLite JDBC/driver | Check Quarkus extension; possibly JVM mode |
| Multi-node | SQLite not shareable | Phase 4: Redis/etcd/Kafka |
| Credentials | Plaintext in DB (OC) | Secret manager/encryption |
| At-least-once | duplicate side-effects | Idempotency + `ToolResultCache` |

## 9. Open Questions

1. Should QOC stay permanently **single-node** (SQLite) or become
   multi-node (Postgres/Redis)?
2. Is the **event-sourcing projection** already sufficient to fully
   derive `Conversation` – or does it remain a separate
   read model?
3. How long should **events/history** be retained (retention)?
4. Should **credentials** go into an external secret manager or an
   encrypted local file?
5. Git snapshots (like OC) or content-addressed FS for QOC?

## 10. Sources (OC Reference)

| Topic | Path:Line |
|---|---|
| SQLite opening | `oc/packages/core/src/database/sqlite.bun.ts:87` |
| WAL pragma | `oc/packages/core/src/database/sqlite.bun.ts:93` |
| DB path/permissions | `oc/packages/core/src/database/database.ts:76-97` |
| XDG data dir | `oc/packages/util/src/global-roots.ts:5` |
| DB filename | `oc/packages/cli/src/database-path.ts:10` |
| Session table/claim | `oc/packages/core/src/session/sql.ts:22`, `store.ts:208-231` |
| Message table | `oc/packages/core/src/session/sql.ts:79` |
| Inbox/pending | `oc/packages/core/src/session/sql.ts:100`, `:125` |
| Instruction tables | `oc/packages/core/src/session/sql.ts:147-172` |
| Event/EventSequence | `oc/packages/core/src/event/sql.ts:4`, `:10` |
| Event sequence upsert | `oc/packages/core/src/bus.ts:414-427` |
| Event insert | `oc/packages/core/src/bus.ts:429-440` |
| Chat history read | `oc/packages/core/src/session/history.ts:113-121` |
| Tool output limits | `oc/packages/core/src/tool-output.ts:13-16` |
| Tool output directory | `oc/packages/core/src/tool-output.ts:57` |
| Snapshot git mechanics | `oc/packages/core/src/git.ts:45-51` |
| Credential table | `oc/packages/core/src/credential/sql.ts:5` |
| Account tokens | `oc/packages/core/src/account/sql.ts:5` |
| Permission table | `oc/packages/core/src/permission/sql.ts:7` |
| KV table | `oc/packages/core/src/kv/sql.ts:5` |

> `oc/` was analyzed read-only and not modified.
## Multi-Memory

# Multi-Memory – selectable storage backends per port

> **Purpose:** Implementation plan for a storage architecture where each
> storage port can individually choose between In-Memory, SQLite, PostgreSQL (and later
> Redis). The goal is configurable intermediate stages> ("DB + Memory-Cache", "Redis Hot Tier", etc.) without code changes.
>
> **Status:** 2026-11-10 (Planning, not implemented)
>
> **References:** [`engineering/storage.md`](./storage.md), [`engineering/storage.md`](./storage.md),
> [`engineering/core.md`](./core.md), [`engineering/core.md`](./core.md).

---

## 1. Problem

Today QOC has a **global** storage switch:

```properties
engine.db.kind=sqlite          # oder postgresql
```

`Engine.wire()` uses a `boolean sqlite` to choose between `Sqlite*`- and
`Sql*`-adapters. There are no In-Memory adapters and no way to store
individual ports differently (e.g. Sessions in DB, Tool-Cache in heap).

Goal: **per-port selection** of the storage backend, so that intermediate
stages like "DB + Memory-Cache" or "Redis Hot Tier" are pure configuration
profiles.

## 2. Core principle

### 2.1 One port, one backend

Each storage port (`SessionStore`, `Journal`, `ConversationStore`, …) is
configured independently:

```properties
# Global default
engine.storage.default=postgres

# Per-port overrides (intermediate stages)
engine.storage.journal=redis
engine.storage.sessions=postgres
engine.storage.conversation=postgres
engine.storage.tool-cache=memory
engine.storage.tool-outputs=memory
engine.storage.snapshots=memory
engine.storage.claims=redis
```

### 2.2 Adapter selection via factory

The only place that knows the backend type is `StorageFactory`:

```java
public final class StorageFactory {
    public static Stores create(StorageConfig config, RuntimeState memory,
                                DataSource dataSource, RedisClient redis) {
        StorageKind defaultKind = config.defaultKind();
        return new Stores(
            sessionStore(config.kindFor("sessions", defaultKind), memory, dataSource, redis),
            conversationStore(config.kindFor("conversation", defaultKind), memory, dataSource, redis),
            journal(config.kindFor("journal", defaultKind), memory, dataSource, redis),
            claimStore(config.kindFor("claims", defaultKind), memory, dataSource, redis),
            approvalStore(config.kindFor("approvals", defaultKind), memory, dataSource, redis),
            instructionStore(config.kindFor("instructions", defaultKind), memory, dataSource, redis),
            workspaceStore(config.kindFor("workspaces", defaultKind), memory, dataSource, redis),
            credentialStore(config.kindFor("credentials", defaultKind), memory, dataSource, redis),
            snapshotStore(config.kindFor("snapshots", defaultKind), memory, dataSource, redis),
            toolOutputStore(config.kindFor("tool-outputs", defaultKind), memory, dataSource, redis),
            toolResultCache(config.kindFor("tool-cache", defaultKind), memory, dataSource, redis)
        );
    }
}
```

`Engine`, `Coordinator`, `Step` and all runtime classes only know the
port interfaces — never the backend type.

## 3. Intermediate stages as configuration profiles

The "stages" are **not code paths**, but **configuration profiles**:

| Stage | Name | Configuration | Description |
|---|---|---|---|
| **0** | Full DB | everything `postgres`/`sqlite` | Current state, restart-capable |
| **1** | DB + Memory-Cache | `tool-cache=memory`, `tool-outputs=memory`, `snapshots=memory` | Hot data in heap, sessions durable |
| **2** | Redis Hot Tier | `journal=redis`, `sessions=redis`, `claims=redis`, rest `postgres` | Fast writes, durable history |
| **3** | Redis + Memory | `sessions=redis`, `journal=redis`, `tool-*=memory`, `conversation=postgres` | Redis for hot, DB for cold |
| **4** | Full Memory | everything `memory` | No DB, no restart (like engineering/storage.md) |

## 4. Package structure

```
engine/
├─ core/port/store/          # Ports (unchanged)
├─ adapter/
│  ├─ sql/                   # PostgreSQL (exists)
│  ├─ sqlite/                # SQLite (exists)
│  ├─ memory/                # In-Memory (new)
│  │  ├─ RuntimeState.java
│  │  ├─ MemoryBudget.java
│  │  ├─ MemoryStores.java
│  │  ├─ InMemorySessionStore.java
│  │  ├─ InMemoryConversationStore.java
│  │  ├─ InMemoryJournal.java
│  │  ├─ InMemoryClaimStore.java
│  │  ├─ InMemoryApprovalStore.java
│  │  ├─ InMemoryInstructionStore.java
│  │  ├─ InMemorySessionWorkspaceStore.java
│  │  ├─ InMemoryCredentialStore.java
│  │  ├─ InMemorySnapshotStore.java
│  │  ├─ InMemoryToolOutputStore.java
│  │  ├─ InMemoryToolResultCache.java
│  │  ├─ InMemoryApprovalSource.java
│  │  ├─ InMemoryQuestionSource.java
│  │  ├─ StaticPolicySource.java
│  │  ├─ InMemoryNotificationChannel.java
│  │  ├─ InProcessEventBus.java
│  │  ├─ DirectSessionWake.java
│  │  ├─ SystemClock.java
│  │  └─ MemoryLimitExceeded.java
│  ├─ redis/                 # Redis (later, optional)
│  ├─ tiered/                # Hybrid (later, optional)
│  ├─ StorageKind.java       # MEMORY | SQLITE | POSTGRES | REDIS
│  ├─ Stores.java            # Record of all ports
│  ├─ StorageConfig.java     # Per-port configuration
│  └─ StorageFactory.java    # only switch
└─ runtime/...               # unchanged (Single Source)
```

## 5. Implementation plan

### Phase 0: Refactoring (no new functionality)

1. Create **`StorageKind` + `Stores` + `StorageConfig`** in `engine/adapter/`.
2. **`SqlStores`** and **`SqliteStores`** as factory methods (bundle the
   existing adapters).
3. Switch **`Engine.wire()`** from `if (sqlite)` to `StorageFactory.create(config, …)`.
   The `sqlite`-boolean chain disappears.
4. **`StorageConfig`** with `defaultKind` and per-port overrides
   (`engine.storage.<port>`).
5. Tests: existing tests must still be green (pure refactor).

### Phase 1: In-Memory adapters

6. Create **`engine/adapter/memory/`**.
7. Implement **`RuntimeState` + `MemoryBudget`**.
8. Implement memory adapters port by port.
9. **TCK** (contract tests) for all ports.
10. **Startup guard**: Memory mode disables `DatabaseMigration` and `Recovery`.
11. **`engine.storage.default=memory`** as configuration.

### Phase 2: Redis adapter (later, on demand)

12. Dependency `quarkus-redis-client` (optional).
13. **`engine/adapter/redis/`** with `RedisSessionStore`, `RedisJournal`,
    `RedisClaimStore`, `RedisToolResultCache`, `RedisToolOutputStore`.
14. TCK for Redis adapters.
15. Configuration: `engine.storage.<port>=redis`, `engine.redis.url=...`.

### Phase 3: Tiered adapter (optional, on demand)

16. **`engine/adapter/tiered/`** with `TieredSessionStore`, `TieredJournal`.
17. Only if stage 3 (Redis + Memory + DB) is needed.

### Phase 4: Build options

18. **Maven profile `storage-memory`** (lean build without DB extensions).
19. **Maven profile `storage-redis`** (with Redis client).
20. Native-Image reflect config for new adapters.

## 6. Redis: do I need it?

**No, not now.** DB + Memory covers everything QOC needs today.

### When Redis would really be needed

| Scenario | Why Redis? | When relevant? |
|---|---|---|
| Multi-Node (2+ instances) | Shared session state, distributed locks | Horizontal scaling |
| Cross-instance ClaimStore | `SET NX EX` instead of DB lock | Multiple processes claim simultaneously |
| Cross-instance Session-Wake | Pub/Sub instead of polling | Subagent results across instances |
| Sub-ms journal latency | Redis as hot path | Journal write becomes bottleneck |

**For QOC today (single-node, GCP VM, local):** None of these scenarios.

### Effort to add Redis later

**1–2 weeks**, because the port architecture makes it possible:

1. New package `engine/adapter/redis/` with adapters for the ports that should
   use Redis.
2. New `StorageKind.REDIS`.
3. Redis client dependency (optional, only with Redis config).
4. Configuration `engine.redis.url`, `engine.storage.<port>=redis`.
5. TCK tests.

**What does not change:** `Engine`, `Coordinator`, `Step`, `SessionService`,
`StorageFactory`, `Stores`, existing adapters.

Redis is therefore **not a now-or-never decision**. The per-port selection
makes it pure adapter add-on work that can be picked up at any time.

## 7. Configuration matrix

| Property | Memory | SQLite | Postgres | Redis |
|---|---|---|---|---|
| `engine.storage.default` | `memory` | `sqlite` | `postgres` | `redis` |
| `engine.db.kind` | – | `sqlite` | `postgresql` | – |
| `engine.recovery.enabled` | `false` | `true` | `true` | `true` |
| `quarkus.datasource.*` | not needed | SQLite-URL | Postgres-URL | – |
| `quarkus.flyway.enabled` | `false` | `true` | `true` | `false` |
| `engine.memory.max-bytes` | set | – | – | – |
| `engine.memory.max-sessions` | set | – | – | – |
| `engine.redis.url` | – | – | – | set |

## 8. Risks and countermeasures

| Risk | Impact | Countermeasure |
|---|---|---|
| Unbounded Growth (Memory) | OOM | `MemoryBudget` + Eviction + Backpressure |
| `ConcurrentHashMap`-race | inconsistent reads | Per-session lock + immutable snapshots |
| Blocking under lock | Pinning/Deadlock | I/O outside the lock |
| Quarkus datasource starts anyway | Startup error | Profile without DB extensions / config guard |
| Native-Image size | large | Maven profile or separate module |
| Recovery accidentally active (Memory) | Inconsistency | Startup guard, `engine.recovery.enabled=false` |
| External side effects duplicated | Data errors | `ToolResultCache` + Idempotency-Key |
| Eviction of running sessions | Data loss | Eviction only for `IDLE`/`FINISHED` |

## 9. References

| Topic | Path |
|---|---|
| Storage ports | `engine/core/port/store/` |
| Runtime ports | `engine/core/port/runtime/` |
| Human ports | `engine/core/port/human/` |
| World ports | `engine/core/port/world/` |
| SQLite adapter (template) | `engine/adapter/sqlite/` |
| SQL adapter (template) | `engine/adapter/sql/` |
| Engine wiring | `quarkus/http/Engine.java` (lines 498–560) |
| In-Memory description | [`engineering/storage.md`](./storage.md) |
| Storage analysis | [`engineering/storage.md`](./storage.md) |
| Core description | [`engineering/core.md`](./core.md) |
| Async/Heartbeat | [`engineering/resilience.md`](./resilience.md) |
| Layering decision | [`engineering/core.md`](./core.md) |
| Task orchestration | [`engineering/orchestration.md`](./orchestration.md) |
| Test matrix | [`Test.md`](./Test.md) |

