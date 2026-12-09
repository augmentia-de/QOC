package de.augmentia.oc.engine.runtime.context;

import de.augmentia.oc.engine.core.contract.provider.Choice;
import de.augmentia.oc.engine.core.contract.provider.GenerationOptions;
import de.augmentia.oc.engine.core.contract.provider.ModelContent;
import de.augmentia.oc.engine.core.contract.provider.ModelInfo;
import de.augmentia.oc.engine.core.contract.provider.ModelMessage;
import de.augmentia.oc.engine.core.contract.provider.OutcomePayload;
import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.contract.tool.ToolSnapshot;
import de.augmentia.oc.engine.core.eval.PermissionRules;
import de.augmentia.oc.engine.core.model.Effect;
import de.augmentia.oc.engine.core.eval.CacheAffinity;
import de.augmentia.oc.engine.core.eval.PromptLoader;
import de.augmentia.oc.engine.core.eval.OutputBudget;
import de.augmentia.oc.engine.core.model.*;
import de.augmentia.oc.engine.core.port.store.Conversation;
import de.augmentia.oc.engine.core.port.store.InstructionStore;
import de.augmentia.oc.engine.core.port.world.InstructionLoader;
import de.augmentia.oc.engine.runtime.skill.SkillCatalog;
import de.augmentia.oc.engine.runtime.skill.SkillSelection;
import de.augmentia.oc.engine.runtime.skill.SkillFilterOptions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.logging.Logger;

/**
 * Builds the neutral {@link Prepared} request: two system blocks at most,
 * delivered history only, the frozen tool snapshot, the engine-computed output
 * budget and the session-stable cache affinity.
 */
public final class ContextBuilder {
    private static final Logger LOG = Logger.getLogger(ContextBuilder.class.getName());

    public static final String STEP_LIMIT_PROMPT = PromptLoader.get("step-limit");

    /** Added when the optional decision model reports insufficient context. */
    static final String ANSWERABILITY_PROMPT =
            "Context check: the available context may be insufficient to answer the user's request. "
            + "Ask a concise clarifying question or gather the missing information before proceeding.";

    /** Added when memory exists but has no supporting facts for the first turn. */
    static final String MEMORY_ANSWERABILITY_PROMPT =
            "Memory check: no stored facts support this question yet. "
            + "Use memory_query, inspect the workspace, or ask a concise clarifying question "
            + "before asserting durable facts.";

    /**
     * Default least-privilege permission rules: deny everything, then explicitly
     * allow the implied permissions (edit implies read, write implies read, etc.).
     * Can be used as the {@code defaultPermissions} constructor argument.
     */
    public static List<Rule> leastPrivilegeDefaults() {
        List<Rule> rules = new ArrayList<>();
        // 1. Default: deny everything
        rules.add(new Rule("*", "*", Effect.DENY));
        // 2. Read: allow (read is needed for edit/write/patch to find old text)
        rules.add(new Rule("read", "*", Effect.ALLOW));
        // 3. External directory: deny (no access outside workspace)
        rules.add(new Rule("external_directory", "*", Effect.DENY));
        // 4. Edit/Write/Patch: deny (nothing changes)
        rules.add(new Rule("edit", "*", Effect.DENY));
        rules.add(new Rule("write", "*", Effect.DENY));
        rules.add(new Rule("patch", "*", Effect.DENY));
        // 5. Shell: every command asks by default. Do not add substring
        //    "safe" rules here: wildcard matching is done on the full command
        //    string, so a pattern such as "*cat*" would also allow
        //    "cat .env; rm -rf .". Read-only allowlists belong in explicit
        //    agent/session rules with a command classifier.
        rules.add(new Rule("shell", "*", Effect.ASK));
        // 6. Secrets: ask (override read for .env)
        rules.add(new Rule("read", "*.env", Effect.ASK));
        rules.add(new Rule("read", "*.env.*", Effect.ASK));
        rules.add(new Rule("read", "*.env.example", Effect.ALLOW));
        return List.copyOf(rules);
    }

    /**
     * Allow-all defaults: everything allowed, with secret protection.
     * OpenCode-compatible (allow-by-default).
     */
    public static List<Rule> allowAllDefaults() {
        List<Rule> rules = new ArrayList<>();
        rules.add(new Rule("*", "*", Effect.ALLOW));
        rules.add(new Rule("read", "*.env", Effect.ASK));
        rules.add(new Rule("read", "*.env.*", Effect.ASK));
        rules.add(new Rule("read", "*.env.example", Effect.ALLOW));
        return List.copyOf(rules);
    }

    /**
     * Returns defaults based on mode: "allow-all" or "least-privilege" (default).
     */
    public static List<Rule> defaults(String mode) {
        return defaults(mode, (java.nio.file.Path) null);
    }

    /**
     * Permission defaults, optionally loaded from a YAML file (see
     * {@link PermissionDefaultsLoader}). Falls back to the hardcoded defaults
     * when the file is missing or unreadable.
     */
    public static List<Rule> defaults(String mode, java.nio.file.Path yamlPath) {
        Map<String, List<Rule>> loaded = PermissionDefaultsLoader.load(yamlPath);
        if (loaded != null) {
            String key = "allow-all".equalsIgnoreCase(mode) ? "allow-all" : "least-privilege";
            List<Rule> rules = loaded.get(key);
            if (rules != null && !rules.isEmpty()) return List.copyOf(rules);
        }
        if ("allow-all".equalsIgnoreCase(mode)) return allowAllDefaults();
        return leastPrivilegeDefaults();
    }

    public static List<Rule> leastPrivilegeDefaults(java.nio.file.Path yamlPath) {
        Map<String, List<Rule>> loaded = PermissionDefaultsLoader.load(yamlPath);
        if (loaded != null) {
            List<Rule> rules = loaded.get("least-privilege");
            if (rules != null && !rules.isEmpty()) return List.copyOf(rules);
        }
        return leastPrivilegeDefaults();
    }

    /** Number of skills visible to this builder, for host diagnostics. */
    public int skillCount() {
        return skills == null ? 0 : skills.all().size();
    }

    /** The base permission rules applied to every execution in this builder. */
    public List<Rule> defaultPermissions() {
        return defaultPermissions;
    }

    private final Conversation conversation;
    private final SkillCatalog skills;
    private final InstructionLoader instructionLoader;
    private final Option<InstructionStore> instructionStore;
    private final SkillFilterOptions skillFilter;
    private final List<Rule> defaultPermissions;
    private volatile de.augmentia.oc.engine.core.port.runtime.DecisionModel decisionModel;
    private volatile de.augmentia.oc.engine.core.contract.tool.ToolSearch toolSearch;
    private volatile int toolSearchMaxResults =
            de.augmentia.oc.engine.core.contract.tool.ToolSearchQuery.DEFAULT_MAX_RESULTS;
    private volatile de.augmentia.oc.engine.core.port.store.MemoryStore memoryStore;
    private volatile MemoryScope memoryScope = MemoryScope.global();
    private volatile boolean memoryScopeExplicit;
    // Memory injection configuration (defaults = efficient relevant mode).
    private volatile String memoryInjectionMode = "relevant";
    private volatile String memoryRetrieval = "top-k";
    private volatile List<String> memoryTags = List.of();
    private volatile de.augmentia.oc.engine.runtime.memory.MemoryEmbeddingProvider memoryEmbeddingProvider =
            de.augmentia.oc.engine.runtime.memory.MemoryEmbeddingProvider.hashing();
    private volatile int memoryInjectTopK = 5;
    private volatile int memoryInjectTokenBudget = 400;
    private volatile boolean memoryCacheEnabled = true;
    // Per-turn cache: key -> memory block string. Bounded LRU.
    private final java.util.Map<String, String> memoryBlockCache =
            java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, String> eldest) {
                    return size() > 256;
                }
            });

    public ContextBuilder(Conversation conversation, SkillCatalog skills) {
        this(conversation, skills, InstructionLoader.none(), Option.none(), SkillFilterOptions.defaults());
    }

    public ContextBuilder(Conversation conversation, SkillCatalog skills, InstructionLoader instructionLoader) {
        this(conversation, skills, instructionLoader, Option.none(), SkillFilterOptions.defaults());
    }

    public ContextBuilder(Conversation conversation, SkillCatalog skills, InstructionLoader instructionLoader,
                         Option<InstructionStore> instructionStore) {
        this(conversation, skills, instructionLoader, instructionStore, SkillFilterOptions.defaults());
    }

    public ContextBuilder(Conversation conversation, SkillCatalog skills, InstructionLoader instructionLoader,
                         Option<InstructionStore> instructionStore, SkillFilterOptions skillFilter) {
        this(conversation, skills, instructionLoader, instructionStore, skillFilter, List.of());
    }

    public ContextBuilder(Conversation conversation, SkillCatalog skills, InstructionLoader instructionLoader,
                         Option<InstructionStore> instructionStore, SkillFilterOptions skillFilter,
                         List<Rule> defaultPermissions) {
        if (conversation == null) throw new IllegalArgumentException("conversation must not be null");
        this.conversation = conversation;
        this.skills = skills == null ? SkillCatalog.empty() : skills;
        this.instructionLoader = instructionLoader == null ? InstructionLoader.none() : instructionLoader;
        this.instructionStore = instructionStore == null ? Option.none() : instructionStore;
        this.skillFilter = skillFilter == null ? SkillFilterOptions.defaults() : skillFilter;
        this.defaultPermissions = defaultPermissions == null ? List.of() : List.copyOf(defaultPermissions);
    }

    /** Optional DecisionModel for context-sufficiency checks (fail-open). */
    public void setDecisionModel(de.augmentia.oc.engine.core.port.runtime.DecisionModel dm) {
        this.decisionModel = dm;
    }

    public de.augmentia.oc.engine.core.port.runtime.DecisionModel decisionModel() {
        return decisionModel;
    }

    /**
     * Optional tool-discovery strategy. Discovered tools are added to the
     * permission-filtered snapshot of the next request only; {@code null}
     * disables the search (default).
     */
    public void setToolSearch(de.augmentia.oc.engine.core.contract.tool.ToolSearch search) {
        this.toolSearch = search;
    }

    public de.augmentia.oc.engine.core.contract.tool.ToolSearch toolSearch() {
        return toolSearch;
    }

    /** Bounds how many tools one search may add (default 5). */
    public void setToolSearchMaxResults(int maxResults) {
        this.toolSearchMaxResults = maxResults <= 0
                ? de.augmentia.oc.engine.core.contract.tool.ToolSearchQuery.DEFAULT_MAX_RESULTS
                : maxResults;
    }

    /** Optional MemoryStore for semantic long-term memory (fail-open). */
    public void setMemoryStore(de.augmentia.oc.engine.core.port.store.MemoryStore ms) {
        this.memoryStore = ms;
        this.memoryBlockCache.clear();
    }

    public de.augmentia.oc.engine.core.port.store.MemoryStore memoryStore() {
        return memoryStore;
    }

    /** Scope used for memory reads; changing it clears the memory block cache. */
    public void setMemoryScope(MemoryScope scope) {
        this.memoryScope = scope == null ? MemoryScope.global() : scope;
        this.memoryScopeExplicit = true;
        this.memoryBlockCache.clear();
    }

    public MemoryScope memoryScope() {
        return memoryScope;
    }

    /** Configure memory injection mode: none / relevant / recent. */
    public void setMemoryInjectionMode(String mode) {
        this.memoryInjectionMode = (mode == null || mode.isBlank()) ? "relevant" : mode.trim().toLowerCase();
        this.memoryBlockCache.clear();
    }

    public String memoryInjectionMode() { return memoryInjectionMode; }

    /** Retrieval strategy: {@code top-k}, {@code all} or {@code none}. */
    public void setMemoryRetrieval(String retrieval) {
        this.memoryRetrieval = (retrieval == null || retrieval.isBlank())
                ? "top-k" : retrieval.trim().toLowerCase();
        this.memoryBlockCache.clear();
    }

    public String memoryRetrieval() {
        return memoryRetrieval;
    }

    /** Optional tag filter for the memory block. Empty = no filter. */
    public void setMemoryTags(List<String> tags) {
        this.memoryTags = tags == null ? List.of() : tags.stream()
                .filter(tag -> tag != null && !tag.isBlank())
                .map(tag -> tag.trim().toLowerCase(java.util.Locale.ROOT))
                .distinct().toList();
        this.memoryBlockCache.clear();
    }

    public List<String> memoryTags() {
        return memoryTags;
    }

    /** Embedding channel for memory retrieval; defaults to feature hashing. */
    public void setMemoryEmbeddingProvider(
            de.augmentia.oc.engine.runtime.memory.MemoryEmbeddingProvider provider) {
        this.memoryEmbeddingProvider = provider == null
                ? de.augmentia.oc.engine.runtime.memory.MemoryEmbeddingProvider.hashing() : provider;
        this.memoryBlockCache.clear();
    }

    public void setMemoryInjectTopK(int k) { this.memoryInjectTopK = Math.max(1, k); }
    public int memoryInjectTopK() { return memoryInjectTopK; }

    public void setMemoryInjectTokenBudget(int budget) { this.memoryInjectTokenBudget = Math.max(0, budget); }
    public int memoryInjectTokenBudget() { return memoryInjectTokenBudget; }

    public void setMemoryCacheEnabled(boolean enabled) { this.memoryCacheEnabled = enabled; if (!enabled) memoryBlockCache.clear(); }
    public boolean memoryCacheEnabled() { return memoryCacheEnabled; }

    /** Build a memory block. queryText drives relevance in 'relevant' mode. */
    public String memoryBlock(String queryText) {
        return memoryBlock(queryText, memoryInjectionMode, memoryInjectTopK, memoryInjectTokenBudget);
    }

    /** Build a memory block with explicit parameters. */
    public String memoryBlock(String queryText, String mode, int topK, int tokenBudget) {
        return memoryBlock(queryText, mode, topK, tokenBudget, memoryScope);
    }

    private String memoryBlock(String queryText, String mode, int topK, int tokenBudget,
                               MemoryScope scope) {
        if (memoryStore == null) return "";
        String m = (mode == null || mode.isBlank()) ? "relevant" : mode.trim().toLowerCase();
        if ("none".equals(m) || "none".equals(memoryRetrieval)) return "";
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        long storeVersion = memoryStore.version();
        String cacheKey = null;
        if (memoryCacheEnabled) {
            cacheKey = (queryText == null ? "" : queryText) + "|" + m + "|" + topK + "|"
                    + tokenBudget + "|" + storeVersion + "|" + effectiveScope.key()
                    + "|" + String.join(",", memoryTags);
            String cached = memoryBlockCache.get(cacheKey);
            if (cached != null) return cached;
        }
        String result = buildMemoryBlock(queryText, m, topK, tokenBudget, effectiveScope);
        if (memoryCacheEnabled && cacheKey != null) {
            memoryBlockCache.put(cacheKey, result);
        }
        return result;
    }

    private String buildMemoryBlock(String queryText, String mode, int topK, int tokenBudget,
                                    MemoryScope scope) {
        try {
            java.util.List<de.augmentia.oc.engine.core.model.Fact> facts;
            if ("all".equals(memoryRetrieval)) {
                facts = memoryStore.query(new de.augmentia.oc.engine.core.model.MemoryQuery(
                        null, null, null, null, Integer.MAX_VALUE, scope, false));
            } else if ("recent".equals(mode)) {
                facts = memoryStore.query(new de.augmentia.oc.engine.core.model.MemoryQuery(
                        null, null, null, null, topK, scope, false));
            } else {
                // relevant
                if (queryText == null || queryText.isBlank()) {
                    facts = memoryStore.query(new de.augmentia.oc.engine.core.model.MemoryQuery(
                        null, null, null, null, topK, scope, false));
                } else {
                    facts = de.augmentia.oc.engine.runtime.memory.RetrievalService.retrieve(
                            memoryStore, queryText, topK, scope, memoryEmbeddingProvider);
                }
            }
            if (facts == null || facts.isEmpty()) return "";
            if (!memoryTags.isEmpty()) {
                facts = facts.stream()
                        .filter(fact -> fact.tags().stream()
                                .anyMatch(tag -> memoryTags.contains(tag.toLowerCase(java.util.Locale.ROOT))))
                        .toList();
                if (facts.isEmpty()) return "";
            }
            StringBuilder sb = new StringBuilder();
            sb.append("## Semantic Memory\n");
            int usedTokens = 0;
            for (de.augmentia.oc.engine.core.model.Fact f : facts) {
                String line = "- " + f.entity() + " / " + f.relation() + " = " + f.value() + "\n";
                int lineTokens = Math.max(1, line.length() / 4);
                if (tokenBudget > 0 && usedTokens + lineTokens > tokenBudget) break;
                sb.append(line);
                usedTokens += lineTokens;
            }
            String out = sb.toString().trim();
            return out.equals("## Semantic Memory") ? "" : out + "\n";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private MemoryScope scopeFor(SessionInfo session) {
        if (memoryScopeExplicit || session == null || session.location() == null) {
            return memoryScope;
        }
        // Local/no-auth sessions have no owner. They still get a stable
        // workspace scope instead of the legacy global scope, so curated
        // memory from the operator API and an unauthenticated session agree.
        String owner = session.ownerId() == null ? "" : session.ownerId();
        return MemoryScope.workspace(session.location().directory(), owner);
    }

    /** Check if the memory store considers the question answerable. Fail-open: true on error. */
    public boolean isMemoryAnswerable(String question) {
        return isMemoryAnswerable(question, memoryScope);
    }

    /** Scoped answerability check used by the prompt preflight. */
    public boolean isMemoryAnswerable(String question, SessionInfo session) {
        return isMemoryAnswerable(question, scopeFor(session));
    }

    private boolean isMemoryAnswerable(String question, MemoryScope scope) {
        if (memoryStore == null || question == null || question.isBlank()) return true;
        try {
            return memoryStore.checkAnswerable(question,
                    scope == null ? MemoryScope.global() : scope).answerable();
        } catch (RuntimeException e) {
            return true;
        }
    }


    /** Returns true if the decision model considers the question answerable given the context. Fail-open: true on error/unavailable. */
    public boolean isAnswerable(String question, String context) {
        if (decisionModel == null || !decisionModel.isAvailable()) return true;
        try {
            de.augmentia.oc.engine.core.model.DecisionResult r = decisionModel.decide(
                    new de.augmentia.oc.engine.core.model.DecisionRequest(
                            "answerable", question == null ? "" : question, java.util.List.of(),
                            context == null ? "" : context, java.util.Map.of()));
            String a = r.answer() == null ? "" : r.answer().trim().toUpperCase(java.util.Locale.ROOT);
            return !(a.equals("NO") || a.equals("FALSE"));
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Bounded context for the optional answerability check (system + recent messages). */
    private static String answerabilityContext(List<String> system, List<ModelMessage> messages) {
        int max = 4000;
        StringBuilder sb = new StringBuilder();
        for (String block : system) {
            appendBounded(sb, block, max);
            if (sb.length() >= max) break;
        }
        int start = Math.max(0, messages.size() - 6);
        for (int i = start; i < messages.size() && sb.length() < max; i++) {
            ModelMessage m = messages.get(i);
            if (m instanceof ModelMessage.User u) {
                appendContent(sb, u.content(), max);
            } else if (m instanceof ModelMessage.Assistant a) {
                appendContent(sb, a.content(), max);
            }
        }
        return sb.toString();
    }

    private static void appendContent(StringBuilder sb, List<ModelContent> content, int max) {
        for (ModelContent c : content) {
            if (c instanceof ModelContent.Text t) {
                appendBounded(sb, t.text(), max);
                if (sb.length() >= max) return;
            }
        }
    }

    private static void appendBounded(StringBuilder sb, String text, int max) {
        if (text == null) return;
        int remaining = max - sb.length();
        if (remaining <= 0) return;
        sb.append(text, 0, Math.min(text.length(), remaining)).append('\n');
    }

    /**
     * One coherent prepare request. The overloads below are kept for callers
     * that only need a subset; new code should pass this record.
     */
    public record PrepareRequest(SessionInfo session, AgentProfile agent, ModelInfo model,
                                 ToolSnapshot tools, Seq afterSeq, int step,
                                 Option<Choice> forcedChoice, Option<String> query,
                                 SkillSelection selection, Option<String> promptCacheKey) {
        public PrepareRequest {
            if (afterSeq == null) afterSeq = Seq.zero();
            if (forcedChoice == null) forcedChoice = Option.none();
            if (query == null) query = Option.none();
            if (promptCacheKey == null) promptCacheKey = Option.none();
        }
    }

    public Prepared prepare(PrepareRequest request) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        return prepare(request.session(), request.agent(), request.model(), request.tools(),
                request.afterSeq(), request.step(), request.forcedChoice(), request.query(),
                request.selection(), request.promptCacheKey());
    }

    public Prepared prepare(SessionInfo session, AgentProfile agent, ModelInfo model,
                            ToolSnapshot tools, Seq afterSeq, int step) {
        return prepare(session, agent, model, tools, afterSeq, step, Option.none(), Option.none());
    }

    public Prepared prepare(SessionInfo session, AgentProfile agent, ModelInfo model,
                            ToolSnapshot tools, Seq afterSeq, int step,
                            Option<Choice> forcedChoice) {
        return prepare(session, agent, model, tools, afterSeq, step, forcedChoice, Option.none());
    }

    public Prepared prepare(SessionInfo session, AgentProfile agent, ModelInfo model,
                            ToolSnapshot tools, Seq afterSeq, int step,
                            Option<Choice> forcedChoice, Option<String> query) {
        return prepare(session, agent, model, tools, afterSeq, step, forcedChoice, query, null);
    }

    public Prepared prepare(SessionInfo session, AgentProfile agent, ModelInfo model,
                            ToolSnapshot tools, Seq afterSeq, int step,
                            Option<Choice> forcedChoice, Option<String> query,
                            SkillSelection selection) {
        return prepare(session, agent, model, tools, afterSeq, step, forcedChoice, query, selection,
                Option.none());
    }

    public Prepared prepare(SessionInfo session, AgentProfile agent, ModelInfo model,
                            ToolSnapshot tools, Seq afterSeq, int step,
                            Option<Choice> forcedChoice, Option<String> query,
                            SkillSelection selection, Option<String> promptCacheKey) {
        if (session == null || agent == null || model == null || tools == null) {
            throw new IllegalArgumentException("context inputs must not be null");
        }
        Seq from = afterSeq == null ? Seq.zero() : afterSeq;
        List<Rule> rules = new ArrayList<>();
        rules.addAll(defaultPermissions);
        rules.addAll(agent.permissions());
        rules.addAll(session.permissions());

        // Runtime filtering (Option A): drop tools whose permission resolves to
        // DENY, so the LLM only sees tools it can actually execute. ASK tools
        // are kept (they may still prompt the user in interactive mode).
        ToolSnapshot filteredTools = filterDeniedTools(tools, rules);
        if (toolSearch != null && query != null && query.isPresent() && !query.orElseThrow().isBlank()) {
            filteredTools = discoverAdditionalTools(filteredTools, tools, rules, query.orElseThrow());
        }

        List<String> system = new ArrayList<>();
        String base = agent.system().orElse(basePrompt(filteredTools));
        if (!base.isBlank()) system.add(base);
        for (InstructionLoader.InstructionFile file
                : instructionLoader.load(session.location().directory())) {
            if (file.text().isBlank()) continue;
            if (file.kind() == InstructionLoader.Kind.SYSTEM) {
                system.clear();
            }
            system.add(file.text());
        }
        String instruction = selection != null
                ? skills.instructions(rules, selection)
                : query != null && query.isPresent() && !query.orElseThrow().isBlank()
                        ? skills.instructions(rules, query.orElseThrow(), skillFilter)
                        : skills.instructions(rules);
        if (!instruction.isBlank()) {
            LOG.fine("skills attached: " + instruction.lines().count() + " instruction lines");
            system.add(instruction);
        }
        // Optional memory block (fail-open). Only for agents allowed to use 'memory'.
        if (memoryStore != null && !"none".equalsIgnoreCase(memoryInjectionMode)) {
            boolean memoryAllowed = PermissionRules.evaluate(rules, "memory", "*") != Effect.DENY;
            if (memoryAllowed) {
                String qText = (query != null && query.isPresent()) ? query.orElse(null) : null;
                String mb = memoryBlock(qText, memoryInjectionMode, memoryInjectTopK,
                        memoryInjectTokenBudget, scopeFor(session));
                if (!mb.isBlank()) system.add(mb);
                // Hint only for tools that are actually present in the frozen
                // snapshot; a store without registered memory tools must not
                // advertise capabilities the model cannot call.
                boolean queryAvailable = hasTool(filteredTools, "memory_query");
                boolean writeAvailable = hasTool(filteredTools, "memory_write");
                if (queryAvailable || writeAvailable) {
                    StringBuilder hint = new StringBuilder("Memory:");
                    if (queryAvailable) {
                        hint.append(" use memory_query before answering when facts may help;");
                    }
                    if (writeAvailable) {
                        hint.append(" use memory_write for durable facts")
                                .append(" (decisions, preferences, project knowledge);");
                    }
                    system.add(hint.toString());
                }
            }
        }
        if (step <= 1 && query != null && query.isPresent()
                && !query.orElseThrow().isBlank()
                && memoryStore != null
                && PermissionRules.evaluate(rules, "memory", "*") != Effect.DENY
                && !isMemoryAnswerable(query.orElseThrow(), session)) {
            system.add(MEMORY_ANSWERABILITY_PROMPT);
        }
        // Keep the compaction checkpoint at the end of the stable system
        // blocks instead of rewriting message index 0 on every compaction.
        checkpoint(session.id()).ifPresent(system::add);

        List<ModelMessage> messages = history(session.id(), from, agent);
        LOG.fine("prepare step=" + step + " messages=" + messages.size() + " tools=" + filteredTools.list().size());
        Option<Choice> toolChoice = forcedChoice == null ? Option.none() : forcedChoice;
        if (toolChoice.isEmpty() && agent.maxSteps() > 0 && step >= agent.maxSteps()) {
            messages.add(new ModelMessage.Assistant(List.of(new ModelContent.Text(STEP_LIMIT_PROMPT))));
            toolChoice = Option.some(new Choice.None());
        }

        // Optional context-sufficiency check: only on the first step of a turn,
        // only when a real query is present, and only when the decision model is
        // available (isAnswerable is fail-open). The result is advisory: it adds
        // one system block instead of blocking or rewriting the user's query.
        if (step <= 1 && query != null && query.isPresent() && !query.orElseThrow().isBlank()
                && !isAnswerable(query.orElseThrow(), answerabilityContext(system, messages))) {
            system.add(ANSWERABILITY_PROMPT);
        }

        String affinity = (promptCacheKey != null && promptCacheKey.isPresent() && !promptCacheKey.orElseThrow().isBlank())
                ? promptCacheKey.orElseThrow()
                : CacheAffinity.affinity(session.id(), Option.none(), Option.none());
        Map<String, String> headers = new LinkedHashMap<>(CacheAffinity.headers(affinity));
        headers.put("X-Project-Id", session.projectId().value());

        int budget = OutputBudget.compute(model.limits().output(), model.limits().context(),
                Option.none(), 0, false);
        GenerationOptions generation = new GenerationOptions(agent.temperature(), Option.some(budget),
                agent.topP(), List.of());

        ModelRef modelRef = session.model().orElse(new ModelRef(model.providerId(), model.id()));
        return new Prepared(modelRef, system, messages, filteredTools.list(), toolChoice, generation, headers,
                Option.some(CacheAffinity.promptCacheKey(affinity)), Map.of());
    }

    private Option<String> checkpoint(SessionId session) {
        if (instructionStore.isEmpty()) return Option.none();
        InstructionStore store = instructionStore.orElseThrow();
        Option<InstructionState> state = store.state(session);
        if (state.isEmpty()) return Option.none();
        String hash = state.orElseThrow().currentValues().get("compaction.summary");
        if (hash == null || hash.isBlank()) return Option.none();
        Option<String> summary = store.blob(hash);
        if (summary.isEmpty()) return Option.none();
        return Option.some(PromptLoader.render("ctx-checkpoint", Map.of(
                "summary", summary.orElseThrow(), "recent", "")));
    }

    private List<ModelMessage> history(SessionId session, Seq afterSeq, AgentProfile agent) {
        Seq from = afterSeq == null ? Seq.zero() : afterSeq;
        Option<InstructionState> state = Option.none();
        if (instructionStore.isPresent()) {
            state = instructionStore.orElseThrow().state(session);
            if (state.isPresent()) from = state.orElseThrow().epochStart();
        }
        List<ModelMessage> messages = ConversationFolding.fold(conversation.messages(session, from));
        // MODE-PLAN: insert reminders as messages (PR-7: logged synthetically).
        boolean hasEnter = messages.stream().anyMatch(m ->
                m instanceof ModelMessage.User u && u.content().stream()
                        .anyMatch(c -> c instanceof ModelContent.Text t
                                && t.text().contains("plan mode")));
        if (agent.planMode() && !hasEnter && !messages.isEmpty()) {
            String reminder = PromptLoader.get("mode-plan-enter");
            int insertAt = Math.max(0, messages.size() - 1);
            messages.add(insertAt, new ModelMessage.User(
                    List.of(new ModelContent.Text(reminder))));
        } else if (!agent.planMode() && hasEnter && !messages.isEmpty()) {
            String reminder = PromptLoader.get("mode-plan-leave");
            int insertAt = Math.max(0, messages.size() - 1);
            messages.add(insertAt, new ModelMessage.User(
                    List.of(new ModelContent.Text(reminder))));
        }
        return messages;
    }

    /**
     * Runtime permission filtering (Option A): drop tools whose permission
     * resolves to DENY for action=toolName, resource="*". ASK tools are kept so
     * they can still prompt the user in interactive mode.
     */
    private static boolean hasTool(ToolSnapshot tools, String name) {
        if (tools == null || name == null) return false;
        for (ToolName tool : tools.definitions().keySet()) {
            if (tool != null && name.equals(tool.value())) return true;
        }
        for (ToolDefinition definition : tools.definitions().values()) {
            if (definition != null && name.equals(definition.effectiveName())) return true;
        }
        return false;
    }

    private static ToolSnapshot filterDeniedTools(ToolSnapshot tools, List<Rule> rules) {        if (tools == null || tools.definitions().isEmpty()) return tools == null ? ToolSnapshot.empty() : tools;
        Map<ToolName, ToolDefinition> kept = new LinkedHashMap<>();
        for (Map.Entry<ToolName, ToolDefinition> e : tools.definitions().entrySet()) {
            // The synthetic submit_result tool carries the agent's structured
            // final answer. It is not a user-facing capability and must stay
            // available even under least-privilege defaults; otherwise every
            // responseSchema-enabled agent would be unable to answer.
            if ("submit_result".equalsIgnoreCase(e.getValue().effectiveName())) {
                kept.put(e.getKey(), e.getValue());
                continue;
            }
            String action = e.getValue().options().permission().orElse(e.getValue().effectiveName());
            Effect effect = PermissionRules.evaluate(rules, action, "*");
            if (effect != Effect.DENY) {
                kept.put(e.getKey(), e.getValue());
            } else {
                LOG.fine("filtering denied tool: " + action);
            }
        }
        return new ToolSnapshot(kept);
    }

    /**
     * Runs the optional tool search and adds discovered tools to the frozen
     * snapshot. Re-applies the permission rules after the search (the search
     * must never widen visibility) and ignores names that are unknown to the
     * registered snapshot (they stay unavailable).
     */
    private ToolSnapshot discoverAdditionalTools(ToolSnapshot allowed, ToolSnapshot all,
                                                 List<Rule> rules, String queryText) {
        java.util.Set<ToolName> discovered;
        try {
            discovered = toolSearch.discover(
                    new de.augmentia.oc.engine.core.contract.tool.ToolSearchQuery(
                            queryText, toolSearchMaxResults), allowed);
        } catch (RuntimeException e) {
            LOG.fine("tool search failed, keeping snapshot: " + e.getMessage());
            return allowed;
        }
        if (discovered == null || discovered.isEmpty()) return allowed;
        Map<ToolName, ToolDefinition> merged = new LinkedHashMap<>(allowed.definitions());
        for (ToolName name : discovered) {
            if (name == null || merged.containsKey(name)) continue;
            ToolDefinition definition = all.definitions().get(name);
            if (definition == null) continue;
            String action = definition.options().permission().orElse(definition.effectiveName());
            if (PermissionRules.evaluate(rules, action, "*") == Effect.DENY) continue;
            merged.put(name, definition);
        }
        return new ToolSnapshot(merged);
    }

    private static String basePrompt(ToolSnapshot tools) {
        List<String> names = tools.list().stream().map(ToolDefinition::effectiveName).toList();
        StringBuilder base = new StringBuilder(
                PromptLoader.get("base-prompt").replace("${tools}", String.join(", ", names)));
        // SYS-GUIDE: tool-specific hints rendered from the snapshot (PR-5).
        boolean hasShell = names.stream().anyMatch(n -> n.equals("shell"));
        boolean hasWrite = names.stream().anyMatch(n -> n.equals("write"));
        boolean hasEdit = names.stream().anyMatch(n -> n.equals("edit"));
        String sysGuide = PromptLoader.get("sys-guide");
        // Extract relevant sections based on available tools.
        if (hasShell || hasWrite || hasEdit) {
            base.append("\n\n").append(sysGuide);
        }
        return base.toString();
    }
}
