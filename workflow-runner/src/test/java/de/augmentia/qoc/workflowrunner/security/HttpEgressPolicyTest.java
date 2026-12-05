package de.augmentia.qoc.workflowrunner.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HttpEgressPolicyTest {

    @AfterEach
    void clearProperties() {
        System.clearProperty(HttpEgressPolicy.ENABLED_PROPERTY);
        System.clearProperty(HttpEgressPolicy.ALLOWED_HOSTS_PROPERTY);
        System.clearProperty(HttpEgressPolicy.ALLOW_PRIVATE_PROPERTY);
        System.clearProperty(HttpEgressPolicy.REQUIRE_TLS_PROPERTY);
    }

    @Test
    void publicAddressIsAllowedByDefault() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, false, List.of());
        assertTrue(policy.check("https://1.1.1.1/path").allowed());
    }

    @Test
    void loopbackAndPrivateAreBlockedByDefault() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, false, List.of());
        assertFalse(policy.check("http://127.0.0.1:8080/").allowed());
        assertFalse(policy.check("http://10.0.0.5/").allowed());
        assertFalse(policy.check("http://192.168.1.1/").allowed());
        assertFalse(policy.check("http://localhost:8080/").allowed());
    }

    @Test
    void allowPrivateOptInAllowsLoopback() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, true, false, List.of());
        assertTrue(policy.check("http://127.0.0.1:8080/").allowed());
        assertTrue(policy.check("http://10.0.0.5/").allowed());
    }

    @Test
    void allowlistedHostBypassesPrivateCheck() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, false, List.of("127.0.0.1"));
        assertTrue(policy.check("http://127.0.0.1:8080/").allowed());
    }

    @Test
    void allowlistedCidrBypassesPrivateCheck() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, false, List.of("10.0.0.0/8"));
        assertTrue(policy.check("http://10.1.2.3/").allowed());
    }

    @Test
    void cloudMetadataIsBlockedEvenWithPrivateOptIn() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, true, false, List.of());
        assertFalse(policy.check("http://169.254.169.254/latest/meta-data").allowed());
    }

    @Test
    void ipv6UniqueLocalIsBlockedByDefault() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, false, List.of());
        assertFalse(policy.check("http://[fd00::1]/").allowed());
    }

    @Test
    void nonHttpSchemesAreBlocked() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, false, List.of());
        assertFalse(policy.check("file:///etc/passwd").allowed());
        assertFalse(policy.check("ftp://example.com/file").allowed());
    }

    @Test
    void tlsRequirementIsEnforced() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, true, List.of());
        assertFalse(policy.check("http://1.1.1.1/").allowed());
        assertTrue(policy.check("https://1.1.1.1/").allowed());
    }

    @Test
    void disabledPolicyAllowsEverything() {
        assertTrue(HttpEgressPolicy.disabled().check("http://127.0.0.1/").allowed());
    }

    @Test
    void fromConfigReadsSystemProperties() {
        System.setProperty(HttpEgressPolicy.ENABLED_PROPERTY, "true");
        System.setProperty(HttpEgressPolicy.ALLOW_PRIVATE_PROPERTY, "true");
        System.setProperty(HttpEgressPolicy.ALLOWED_HOSTS_PROPERTY, "example.test,10.0.0.0/8");
        System.setProperty(HttpEgressPolicy.REQUIRE_TLS_PROPERTY, "false");

        HttpEgressPolicy policy = HttpEgressPolicy.fromConfig();
        assertTrue(policy.check("http://127.0.0.1/").allowed());
        assertTrue(policy.check("http://example.test/").allowed());
        assertTrue(policy.check("http://10.9.8.7/").allowed());
    }

    @Test
    void wildcardAllowlistAllowsEveryHostButKeepsSchemeCheck() {
        HttpEgressPolicy policy = new HttpEgressPolicy(true, false, false, List.of("*"));
        assertTrue(policy.check("http://127.0.0.1/").allowed());
        assertFalse(policy.check("file:///etc/passwd").allowed());
    }
}
