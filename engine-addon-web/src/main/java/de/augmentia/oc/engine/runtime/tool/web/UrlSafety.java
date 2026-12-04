package de.augmentia.oc.engine.runtime.tool.web;

import java.net.URI;
import java.util.Locale;

/**
 * Shared URL guard for outbound tools. It blocks literal loopback, link-local,
 * private and metadata destinations. This is a first line of defence; it is not
 * a DNS-rebinding-proof sandbox. Tools that need full egress control must be
 * run behind a network policy or proxy.
 */
public final class UrlSafety {

    private UrlSafety() {
    }

    public static void requireHttpScheme(URI uri) {
        String scheme = uri == null ? null : uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IllegalArgumentException("URL must use http:// or https://");
        }
    }

    public static void validateDestination(URI uri) {
        String host = uri == null ? null : uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("URL must contain a host");
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        // URI.getHost() keeps the brackets around IPv6 literals.
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (normalized.equals("localhost") || normalized.equals("metadata")
                || normalized.equals("metadata.google.internal")) {
            throw new IllegalArgumentException("destination is not allowed");
        }
        if (normalized.startsWith("127.") || normalized.startsWith("10.")
                || normalized.startsWith("192.168.") || normalized.startsWith("169.254.")
                || normalized.startsWith("0.") || normalized.equals("::1")
                || normalized.startsWith("fe80:") || normalized.startsWith("fc")
                || normalized.startsWith("fd")) {
            throw new IllegalArgumentException("destination is not allowed");
        }
        if (normalized.startsWith("172.")) {
            String[] parts = normalized.split("\\.");
            if (parts.length > 1) {
                try {
                    int second = Integer.parseInt(parts[1]);
                    if (second >= 16 && second <= 31) {
                        throw new IllegalArgumentException("destination is not allowed");
                    }
                } catch (NumberFormatException ignored) {
                    // Not an IPv4 literal; leave it to normal URL handling.
                }
            }
        }
    }

    /** Convenience for tools that always fetch: scheme and destination. */
    public static void validateHttpUrl(URI uri) {
        requireHttpScheme(uri);
        validateDestination(uri);
    }
}
