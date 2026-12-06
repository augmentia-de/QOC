package de.augmentia.oc.engine.core.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MemoryConflictPolicyTest {

    @Test
    void parsesSupportedAliases() {
        assertThat(MemoryConflictPolicy.parse(null))
                .isEqualTo(MemoryConflictPolicy.RETIRE_ON_CONFLICT);
        assertThat(MemoryConflictPolicy.parse("multi-value"))
                .isEqualTo(MemoryConflictPolicy.MULTI_VALUE);
        assertThat(MemoryConflictPolicy.parse("multi"))
                .isEqualTo(MemoryConflictPolicy.MULTI_VALUE);
        assertThat(MemoryConflictPolicy.parse("reject"))
                .isEqualTo(MemoryConflictPolicy.REJECT);
        assertThat(MemoryConflictPolicy.parse("single"))
                .isEqualTo(MemoryConflictPolicy.RETIRE_ON_CONFLICT);
    }

    @Test
    void rejectsUnknownPolicies() {
        assertThatThrownBy(() -> MemoryConflictPolicy.parse("whatever"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
