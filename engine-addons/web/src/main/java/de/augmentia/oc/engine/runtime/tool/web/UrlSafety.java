package de.augmentia.oc.engine.runtime.tool.web;

import java.net.InetAddress;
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
        // Resolve the host and block private / loopback / link-local targets.
        // This is a best-effort check; a rebinding between resolution and the
        // actual connect would still require an egress proxy to be fully safe.
        try {
            for (InetAddress address : InetAddress.getAllByName(normalized)) {
                if (isBlockedAddress(address)) {
                    throw new IllegalArgumentException("destination is not allowed");
                }
            }
        } catch (java.net.UnknownHostException e) {
            throw new IllegalArgumentException("cannot resolve destination host");
        }
    }

    private static boolean isBlockedAddress(InetAddress address) {
        if (address == null) return true;
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        // IPv6 unique local addresses (fc00::/7).
        return bytes != null && bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }

    /** Convenience for tools that always fetch: scheme and destination. */
    public static void validateHttpUrl(URI uri) {
        requireHttpScheme(uri);
        validateDestination(uri);
    }
}
