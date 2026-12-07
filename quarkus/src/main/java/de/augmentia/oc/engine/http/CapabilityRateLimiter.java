package de.augmentia.oc.engine.http;

import java.util.concurrent.ConcurrentHashMap;

/** Small in-process rate limiter for token-capability endpoints. */
public final class CapabilityRateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;
    private static final ConcurrentHashMap<String, Window> WINDOWS = new ConcurrentHashMap<>();

    private CapabilityRateLimiter() {}

    public static boolean allow(String key, int limit) {
        if (limit <= 0) return true;
        String effective = key == null || key.isBlank() ? "unknown" : key;
        long now = System.currentTimeMillis();
        Window window = WINDOWS.computeIfAbsent(effective, ignored -> new Window(now));
        synchronized (window) {
            if (now - window.startedAt >= WINDOW_MILLIS) {
                window.startedAt = now;
                window.count = 0;
            }
            if (window.count >= limit) return false;
            window.count++;
            return true;
        }
    }

    public static void clear() {
        WINDOWS.clear();
    }

    private static final class Window {
        private long startedAt;
        private int count;

        private Window(long startedAt) {
            this.startedAt = startedAt;
        }
    }
}
