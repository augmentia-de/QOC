package de.augmentia.oc.engine.runtime.memory;

import java.util.Locale;

/**
 * Lightweight feature-hashing embedding used as a lexical vector signal.
 * This is not a neural embedding model; it gives the retriever a second,
 * cheap similarity channel without an external vector store.
 */
public final class MemoryEmbedding {

    public static final int DIMENSIONS = 256;

    private MemoryEmbedding() {
    }

    public static double[] vector(String text) {
        double[] vector = new double[DIMENSIONS];
        if (text == null || text.isBlank()) return vector;
        for (String token : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_]+")) {
            if (token.length() < 2) continue;
            int hash = token.hashCode();
            int index = Math.floorMod(hash, DIMENSIONS);
            vector[index] += (hash & 1) == 0 ? 1.0 : -1.0;
        }
        double norm = 0.0;
        for (double value : vector) norm += value * value;
        if (norm == 0.0) return vector;
        double length = Math.sqrt(norm);
        for (int i = 0; i < vector.length; i++) vector[i] /= length;
        return vector;
    }

    public static double cosine(double[] left, double[] right) {
        if (left == null || right == null || left.length != right.length) return 0.0;
        double dot = 0.0;
        for (int i = 0; i < left.length; i++) dot += left[i] * right[i];
        return Math.max(0.0, Math.min(1.0, dot));
    }
}
