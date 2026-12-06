package de.augmentia.oc.engine.runtime.memory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryEmbeddingTest {

    @Test
    void producesNormalizedVectors() {
        double[] vector = MemoryEmbedding.vector("Quarkus version 3.40");
        double norm = 0.0;
        for (double value : vector) norm += value * value;
        assertEquals(1.0, norm, 0.0001);
    }

    @Test
    void similarTextsHaveHigherCosineThanUnrelatedTexts() {
        double[] query = MemoryEmbedding.vector("Quarkus version");
        double similar = MemoryEmbedding.cosine(query, MemoryEmbedding.vector("Quarkus version 3.40"));
        double unrelated = MemoryEmbedding.cosine(query, MemoryEmbedding.vector("Kafka topic partition"));

        assertTrue(similar > unrelated);
    }
}
