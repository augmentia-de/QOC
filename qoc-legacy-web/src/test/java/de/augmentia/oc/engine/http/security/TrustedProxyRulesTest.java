package de.augmentia.oc.engine.http.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrustedProxyRulesTest {

    @Test
    void remotePeerIsTheTrustAnchor() {
        List<String> trusted = List.of("10.0.0.0/8");

        assertTrue(TrustedProxy.isTrusted(trusted, "10.2.3.4"));
        assertFalse(TrustedProxy.isTrusted(trusted, "127.0.0.1"));
        assertFalse(TrustedProxy.isTrusted(trusted, "192.168.1.10"));
    }
}
