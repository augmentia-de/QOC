package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.runtime.memory.MemoryEmbedding;
import de.augmentia.oc.engine.runtime.memory.MemoryEmbeddingProvider;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Optional OpenAI-compatible embeddings endpoint. If no URL is configured, or
 * the call fails, the deterministic feature-hashing embedding is used.
 */
@ApplicationScoped
public class HttpMemoryEmbeddingProvider implements MemoryEmbeddingProvider {

    @Inject
    @ConfigProperty(name = "engine.memory.embedding.url")
    java.util.Optional<String> embeddingUrl;

    @Inject
    @ConfigProperty(name = "engine.memory.embedding.model", defaultValue = "text-embedding-3-small")
    String embeddingModel;

    @Inject
    @ConfigProperty(name = "engine.provider.api-key", defaultValue = "demo-key")
    String apiKey;

    @Override
    public double[] embed(String text) {
        if (text == null || text.isBlank()) return MemoryEmbedding.vector(text);
        String url = embeddingUrl == null ? "" : embeddingUrl.orElse("").trim();
        if (url.isEmpty()) return MemoryEmbedding.vector(text);
        try {
            String body = Json.encode(JsonValue.of(Map.of(
                    "model", JsonValue.of(embeddingModel),
                    "input", JsonValue.of(text))));
            HttpRequest.Builder request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            if (apiKey != null && !apiKey.isBlank()) {
                request.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> response = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build()
                    .send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return MemoryEmbedding.vector(text);
            JsonValue parsed = Json.parse(response.body()).valueOrNull();
            if (!(parsed instanceof JsonValue.Obj object)) return MemoryEmbedding.vector(text);
            if (!(object.values().get("data") instanceof JsonValue.Arr data) || data.values().isEmpty()) {
                return MemoryEmbedding.vector(text);
            }
            if (!(data.values().get(0) instanceof JsonValue.Obj first)
                    || !(first.values().get("embedding") instanceof JsonValue.Arr values)) {
                return MemoryEmbedding.vector(text);
            }
            List<Double> vector = new ArrayList<>();
            for (JsonValue value : values.values()) {
                if (!(value instanceof JsonValue.Num number)) return MemoryEmbedding.vector(text);
                vector.add(number.value().doubleValue());
            }
            if (vector.isEmpty()) return MemoryEmbedding.vector(text);
            double[] result = new double[vector.size()];
            for (int i = 0; i < result.length; i++) result[i] = vector.get(i);
            return result;
        } catch (Exception e) {
            return MemoryEmbedding.vector(text);
        }
    }
}
