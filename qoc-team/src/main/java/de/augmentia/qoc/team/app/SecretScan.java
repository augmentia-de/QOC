package de.augmentia.qoc.team.app;

import java.util.regex.Pattern;

/** Small secret scan; no dependency on engine-internal importers. */
final class SecretScan {

    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?i)-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----"),
            Pattern.compile("(?i)\\b(sk|pk|rk)-[a-z0-9_-]{16,}"),
            Pattern.compile("(?i)\\b(ghp|gho|ghu|ghs|ghr)_[a-z0-9]{20,}"),
            Pattern.compile("(?i)\\bxox[baprs]-[a-z0-9-]{10,}"),
            Pattern.compile("(?i)api[_-]?key\\s*[=:]\\s*['\"]?[^\\s'\"]{12,}"),
            Pattern.compile("(?i)(password|passwd|secret|token)\\s*[=:]\\s*['\"]?[^\\s'\"]{8,}")
    };

    private SecretScan() {
    }

    static boolean hasSecret(String text) {
        if (text == null) return false;
        for (Pattern p : PATTERNS) {
            if (p.matcher(text).find()) return true;
        }
        return false;
    }
}
