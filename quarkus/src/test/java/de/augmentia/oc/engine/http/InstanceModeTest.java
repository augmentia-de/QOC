package de.augmentia.oc.engine.http;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InstanceModeTest {

    @Test
    void defaultsToSingle() {
        assertThat(InstanceMode.parse(null)).isEqualTo(InstanceMode.SINGLE);
        assertThat(InstanceMode.parse("")).isEqualTo(InstanceMode.SINGLE);
        assertThat(InstanceMode.parse(" SINGLE ")).isEqualTo(InstanceMode.SINGLE);
    }

    @Test
    void rejectsUnsupportedMultiInstance() {
        assertThatThrownBy(() -> InstanceMode.parse("multi"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not supported");
    }

    @Test
    void rejectsUnknownModes() {
        assertThatThrownBy(() -> InstanceMode.parse("cluster"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown");
    }
}
