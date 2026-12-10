package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.runtime.memory.MemoryEmbedding;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class HttpMemoryEmbeddingProviderTest {

    @Test
    void fallsBackToHashingWhenNoRemoteEndpointIsConfigured() {
        HttpMemoryEmbeddingProvider provider = new HttpMemoryEmbeddingProvider();
        provider.embeddingUrl = Optional.empty();
        provider.embeddingModel = "test";
        provider.apiKey = "test";

        double[] vector = provider.embed("Quarkus version 3.40");

        assertNotNull(vector);
        assertEquals(MemoryEmbedding.DIMENSIONS, vector.length);
    }
}
