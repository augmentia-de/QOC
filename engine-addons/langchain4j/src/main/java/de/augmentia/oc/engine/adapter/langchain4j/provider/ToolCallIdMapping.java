package de.augmentia.oc.engine.adapter.langchain4j.provider;

import de.augmentia.oc.engine.core.model.CallId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bidirectional, bounded mapping between QOC {@link CallId}s and the original
 * provider tool-call ids.
 *
 * <p>QOC call ids are strictly {@code call_<64 hex>} ({@link CallId#parse}), so
 * a provider id such as {@code call_abc123} cannot be used verbatim. The
 * mapping must survive across requests: a later request re-sends the assistant
 * tool call and the matching tool result, both referencing the same QOC id. An
 * unbounded map would grow for the lifetime of the process, therefore this is
 * an LRU map with a hard cap (default 10 000 entries, configurable via
 * {@code qoc.langchain4j.call-id-cache.max}).</p>
 */
final class ToolCallIdMapping {

    static final int DEFAULT_MAX_ENTRIES = 10_000;
    private static final String MAX_PROPERTY = "qoc.langchain4j.call-id-cache.max";

    private final Map<CallId, String> originalIds;
    private final AtomicLong generated = new AtomicLong();

    ToolCallIdMapping() {
        this(configuredMax());
    }

    ToolCallIdMapping(int maxEntries) {
        int max = Math.max(1, maxEntries);
        this.originalIds = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<CallId, String> eldest) {
                return size() > max;
            }
        });
    }

    /** Registers a provider id and returns the QOC id used in events and models. */
    CallId register(String providerId) {
        CallId callId = CallId.create();
        generated.incrementAndGet();
        if (providerId != null && !providerId.isBlank()) {
            originalIds.put(callId, providerId);
        }
        return callId;
    }

    /** Returns the provider id for a QOC id, or the QOC id as last resort. */
    String original(CallId callId) {
        if (callId == null) return "";
        String original = originalIds.get(callId);
        return original == null ? callId.value() : original;
    }

    int size() {
        return originalIds.size();
    }

    long generatedCount() {
        return generated.get();
    }

    private static int configuredMax() {
        String raw = System.getProperty(MAX_PROPERTY);
        if (raw == null || raw.isBlank()) raw = System.getenv("QOC_LC_CALL_ID_CACHE_MAX");
        if (raw == null || raw.isBlank()) return DEFAULT_MAX_ENTRIES;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return DEFAULT_MAX_ENTRIES;
        }
    }
}
