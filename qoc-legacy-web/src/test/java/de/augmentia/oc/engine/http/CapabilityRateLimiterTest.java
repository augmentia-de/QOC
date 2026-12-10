package de.augmentia.oc.engine.http;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CapabilityRateLimiterTest {

    @AfterEach
    void clear() {
        CapabilityRateLimiter.clear();
    }

    @Test
    void allowsUpToTheLimitPerWindow() {
        assertThat(CapabilityRateLimiter.allow("ip", 2)).isTrue();
        assertThat(CapabilityRateLimiter.allow("ip", 2)).isTrue();
        assertThat(CapabilityRateLimiter.allow("ip", 2)).isFalse();
        assertThat(CapabilityRateLimiter.allow("other", 2)).isTrue();
    }
}
