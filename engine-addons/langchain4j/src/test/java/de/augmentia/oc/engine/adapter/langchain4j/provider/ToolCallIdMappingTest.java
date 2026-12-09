package de.augmentia.oc.engine.adapter.langchain4j.provider;

import de.augmentia.oc.engine.core.model.CallId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolCallIdMappingTest {

    @Test
    void mapsProviderIdsBothWays() {
        ToolCallIdMapping mapping = new ToolCallIdMapping(10);
        CallId callId = mapping.register("call_provider_1");

        assertThat(mapping.original(callId)).isEqualTo("call_provider_1");
    }

    @Test
    void fallsBackToTheQocIdForUnknownMappings() {
        ToolCallIdMapping mapping = new ToolCallIdMapping(10);
        CallId callId = CallId.create();

        assertThat(mapping.original(callId)).isEqualTo(callId.value());
        assertThat(mapping.original(null)).isEmpty();
    }

    @Test
    void keepsOnlyTheMostRecentlyUsedEntries() {
        ToolCallIdMapping mapping = new ToolCallIdMapping(2);
        CallId first = mapping.register("provider-a");
        CallId second = mapping.register("provider-b");
        assertThat(mapping.original(first)).isEqualTo("provider-a");
        assertThat(mapping.original(second)).isEqualTo("provider-b");

        CallId third = mapping.register("provider-c");

        assertThat(mapping.size()).isEqualTo(2);
        assertThat(mapping.original(third)).isEqualTo("provider-c");
        assertThat(mapping.original(first)).isEqualTo(first.value());
        assertThat(mapping.generatedCount()).isEqualTo(3);
    }

    @Test
    void blankProviderIdsAreNotStored() {
        ToolCallIdMapping mapping = new ToolCallIdMapping(10);
        CallId callId = mapping.register(" ");

        assertThat(mapping.size()).isZero();
        assertThat(mapping.original(callId)).isEqualTo(callId.value());
    }
}
