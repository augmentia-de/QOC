package de.augmentia.oc.engine.http;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class SseLiveBufferTest {

    @Test
    void dropsOldestWhenFullButKeepsNewest() throws Exception {
        SseLiveBuffer buffer = new SseLiveBuffer(2);
        buffer.offer("one");
        buffer.offer("two");
        buffer.offer("three");

        assertThat(buffer.dropped()).isEqualTo(1);
        assertThat(buffer.poll(0, TimeUnit.MILLISECONDS)).isEqualTo("two");
        assertThat(buffer.poll(0, TimeUnit.MILLISECONDS)).isEqualTo("three");
        assertThat(buffer.size()).isZero();
    }
}
