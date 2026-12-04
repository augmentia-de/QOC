package de.augmentia.oc.engine.runtime.context;

import de.augmentia.oc.engine.core.contract.context.CompactionStrategy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CompactionStrategiesTest {

    @Test
    void truncateKeepsHeadAndTail() {
        String raw = "a".repeat(20) + "middle" + "b".repeat(20);
        String compacted = CompactionStrategies.TRUNCATE.compact(raw, Map.of("maxChars", 20));

        assertThat(compacted).startsWith("aaaaaaaaaa");
        assertThat(compacted).contains("[... omitted ...]");
        assertThat(compacted).endsWith("bbbbbbbbbb");
    }

    @Test
    void lookupFallsBackToTruncate() {
        List<CompactionStrategy> builtIns = CompactionStrategies.builtIns();
        assertThat(builtIns).extracting(CompactionStrategy::name).contains("truncate");
        assertThat(CompactionStrategies.byName("missing")).isSameAs(CompactionStrategies.TRUNCATE);
        assertThat(CompactionStrategies.byName(null)).isSameAs(CompactionStrategies.TRUNCATE);
        assertThat(CompactionStrategies.discover()).contains(CompactionStrategies.TRUNCATE);
    }
}
