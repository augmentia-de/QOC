package de.augmentia.oc.engine.runtime.memory;

/**
 * Optional embedding channel for memory retrieval. The default host uses
 * feature hashing; a deployment can supply a neural embedding provider.
 */
@FunctionalInterface
public interface MemoryEmbeddingProvider {

    double[] embed(String text);

    static MemoryEmbeddingProvider hashing() {
        return MemoryEmbedding::vector;
    }
}
