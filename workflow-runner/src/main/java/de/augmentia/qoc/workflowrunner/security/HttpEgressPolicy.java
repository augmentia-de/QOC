package de.augmentia.qoc.workflowrunner.security;

import de.augmentia.qoc.workflowrunner.config.FactoryData;

import java.net.InetAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Egress guard for generic workflow HTTP calls ({@code rest_call},
 * {@code node_http_request}).
 *
 * <p>Public HTTP(S) endpoints are allowed by default. Loopback, link-local,
 * site-local and IPv6 unique-local addresses are blocked unless the host is
 * explicitly allowlisted or private addresses are enabled for a trusted
 * deployment. The cloud metadata addresses are always blocked unless they are
 * explicitly allowlisted.</p>
 *
 * <p>Configuration is read from system properties first and environment
 * variables second:</p>
 * <ul>
 *   <li>{@code engine.http.egress.enabled} / {@code ENGINE_HTTP_EGRESS_ENABLED}
 *       (default {@code true})</li>
 *   <li>{@code engine.http.egress.allowed-hosts} /
 *       {@code ENGINE_HTTP_EGRESS_ALLOWED_HOSTS} (comma/semicolon separated
 *       hosts, IPs or CIDRs; {@code *} allows every host)</li>
 *   <li>{@code engine.http.egress.allow-private} /
 *       {@code ENGINE_HTTP_EGRESS_ALLOW_PRIVATE} (default {@code false})</li>
 *   <li>{@code engine.http.egress.require-tls} /
 *       {@code ENGINE_HTTP_EGRESS_REQUIRE_TLS} (default {@code false})</li>
 * </ul>
 *
 * <p>The check resolves the host and validates every returned address. DNS
 * rebinding between this check and the actual connection is not fully solved;
 * a hardened deployment should combine this guard with a network-level egress
 * proxy.</p>
 */
public final class HttpEgressPolicy {

    public static final String ENABLED_PROPERTY = "engine.http.egress.enabled";
    public static final String ENABLED_ENV = "ENGINE_HTTP_EGRESS_ENABLED";
    public static final String ALLOWED_HOSTS_PROPERTY = "engine.http.egress.allowed-hosts";
    public static final String ALLOWED_HOSTS_ENV = "ENGINE_HTTP_EGRESS_ALLOWED_HOSTS";
    public static final String ALLOW_PRIVATE_PROPERTY = "engine.http.egress.allow-private";
    public static final String ALLOW_PRIVATE_ENV = "ENGINE_HTTP_EGRESS_ALLOW_PRIVATE";
    public static final String REQUIRE_TLS_PROPERTY = "engine.http.egress.require-tls";
    public static final String REQUIRE_TLS_ENV = "ENGINE_HTTP_EGRESS_REQUIRE_TLS";

    private static final String IMDS_IPV4 = "169.254.169.254";
    private static final String IMDS_IPV6 = "fd00:ec2::254";

    private final boolean enabled;
    private final boolean allowPrivate;
    private final boolean requireTls;
    private final List<String> allowedHosts;

    public HttpEgressPolicy(boolean enabled, boolean allowPrivate, boolean requireTls,
                            List<String> allowedHosts) {
        this.enabled = enabled;
        this.allowPrivate = allowPrivate;
        this.requireTls = requireTls;
        this.allowedHosts = allowedHosts == null ? List.of() : List.copyOf(allowedHosts);
    }

    /** Reads the policy from system properties/environment. */
    public static HttpEgressPolicy fromConfig() {
        return new HttpEgressPolicy(
                bool(FactoryData.read(ENABLED_PROPERTY, ENABLED_ENV), true),
                bool(FactoryData.read(ALLOW_PRIVATE_PROPERTY, ALLOW_PRIVATE_ENV), false),
                bool(FactoryData.read(REQUIRE_TLS_PROPERTY, REQUIRE_TLS_ENV), false),
                split(FactoryData.read(ALLOWED_HOSTS_PROPERTY, ALLOWED_HOSTS_ENV))
        );
    }

    /** Policy used by tests and embedded hosts that enforce egress elsewhere. */
    public static HttpEgressPolicy disabled() {
        return new HttpEgressPolicy(false, true, false, List.of());
    }

    /**
     * @return an allowed decision or a blocked decision with a stable reason.
     */
    public Decision check(String url) {
        if (url == null || url.isBlank()) return Decision.deny("url is blank");
        if (!enabled) return Decision.allow();

        final URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            return Decision.deny("invalid url: " + e.getMessage());
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return Decision.deny("scheme not allowed: " + scheme);
        }
        if (requireTls && !"https".equals(scheme)) {
            return Decision.deny("tls required but scheme is " + scheme);
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) return Decision.deny("invalid host");
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }

        String normalized = host.toLowerCase(Locale.ROOT);
        boolean explicitlyAllowed = explicitlyAllowed(normalized);
        if (explicitlyAllowed) return Decision.allow();

        if (!allowPrivate && (normalized.equals("localhost") || normalized.endsWith(".localhost"))) {
            return Decision.deny("loopback host not allowed: " + host);
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (Exception e) {
            return Decision.deny("cannot resolve host: " + host);
        }
        for (InetAddress address : addresses) {
            String reason = blockedReason(address);
            if (reason != null) return Decision.deny(reason + ": " + address.getHostAddress());
        }
        return Decision.allow();
    }

    private boolean explicitlyAllowed(String host) {
        for (String allowed : allowedHosts) {
            if (allowed == null || allowed.isBlank()) continue;
            String a = allowed.trim().toLowerCase(Locale.ROOT);
            if ("*".equals(a)) return true;
            if (a.contains("/")) {
                if (isInCidr(host, a)) return true;
            } else if (host.equals(a) || host.endsWith("." + a)) {
                return true;
            }
        }
        return false;
    }

    private String blockedReason(InetAddress address) {
        String ip = address.getHostAddress();
        if (ip.equals(IMDS_IPV4) || ip.equalsIgnoreCase(IMDS_IPV6)) {
            return "cloud metadata address not allowed";
        }
        if (address.isAnyLocalAddress()) return "any-local address not allowed";
        if (address.isMulticastAddress()) return "multicast address not allowed";
        if (!allowPrivate) {
            if (address.isLoopbackAddress()) return "loopback address not allowed";
            if (address.isLinkLocalAddress()) return "link-local address not allowed";
            if (address.isSiteLocalAddress()) return "private address not allowed";
            if (isIpv6UniqueLocal(address)) return "unique-local address not allowed";
        }
        return null;
    }

    private static boolean isIpv6UniqueLocal(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
    }

    private static boolean isInCidr(String ip, String cidr) {
        try {
            String[] parts = cidr.split("/");
            if (parts.length != 2) return false;
            InetAddress ipAddr = InetAddress.getByName(ip);
            InetAddress netAddr = InetAddress.getByName(parts[0]);
            int prefix = Integer.parseInt(parts[1]);
            byte[] ipBytes = ipAddr.getAddress();
            byte[] netBytes = netAddr.getAddress();
            if (ipBytes.length != netBytes.length) return false;
            int fullBytes = prefix / 8;
            int bits = prefix % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (ipBytes[i] != netBytes[i]) return false;
            }
            if (bits > 0 && fullBytes < ipBytes.length) {
                int mask = 0xFF << (8 - bits);
                if ((ipBytes[fullBytes] & mask) != (netBytes[fullBytes] & mask)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean bool(String value, boolean fallback) {
        if (value == null || value.isBlank()) return fallback;
        return Boolean.parseBoolean(value.trim());
    }

    private static List<String> split(String value) {
        if (value == null || value.isBlank()) return List.of();
        List<String> out = new ArrayList<>();
        for (String part : value.trim().split("[,;\\s]+")) {
            if (!part.isBlank()) out.add(part.trim());
        }
        return List.copyOf(out);
    }

    public record Decision(boolean allowed, String reason) {
        public Decision {
            reason = reason == null ? "" : reason;
        }

        static Decision allow() {
            return new Decision(true, "");
        }

        static Decision deny(String reason) {
            return new Decision(false, reason);
        }
    }
}
