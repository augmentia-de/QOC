package de.augmentia.oc.engine.runtime.memory;

import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * BM25 + graph-expansion retrieval for prompt memory injection.
 *
 * <p>This is the engine-side counterpart of the addon memory tool retriever.
 * It keeps the prompt path independent from optional addons.</p>
 */
public final class RetrievalService {

    private static final double K1 = 1.5;
    private static final double B = 0.75;
    private static final int MAX_CANDIDATES = 2_000;
    private static final int MAX_TOP_K = 100;
    private static final double VECTOR_MIN = 0.12;
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "from", "that", "this", "der", "die", "das",
            "und", "oder", "ein", "eine", "einer", "mit", "von", "zu", "im", "in",
            "is", "are", "was", "were", "be", "to", "of", "on", "at");

    private RetrievalService() {
    }

    public static List<Fact> retrieve(MemoryStore store, String text, int topK) {
        return retrieve(store, text, topK, MemoryScope.global());
    }

    public static List<Fact> retrieve(MemoryStore store, String text, int topK, MemoryScope scope) {
        return retrieve(store, text, topK, scope, MemoryEmbeddingProvider.hashing());
    }

    public static List<Fact> retrieve(MemoryStore store, String text, int topK, MemoryScope scope,
                                      MemoryEmbeddingProvider embedding) {
        MemoryQuery query = new MemoryQuery(null, null, null, null, topK, scope, false);
        return retrieve(store, query, text, topK, false, Instant.now(), embedding);
    }

    public static List<Fact> retrieve(MemoryStore store, String entity, String relation,
                                      String text, int topK, boolean includeRetired) {
        return retrieve(store, entity, relation, text, topK, includeRetired, MemoryScope.global());
    }

    public static List<Fact> retrieve(MemoryStore store, String entity, String relation,
                                      String text, int topK, boolean includeRetired,
                                      MemoryScope scope) {
        return retrieve(store, entity, relation, text, topK, includeRetired, scope,
                MemoryEmbeddingProvider.hashing());
    }

    public static List<Fact> retrieve(MemoryStore store, String entity, String relation,
                                      String text, int topK, boolean includeRetired,
                                      MemoryScope scope, MemoryEmbeddingProvider embedding) {
        MemoryQuery query = new MemoryQuery(entity, relation, null, null, topK, scope, false);
        return retrieve(store, query, text, topK, includeRetired, Instant.now(), embedding);
    }

    public static List<Fact> retrieve(MemoryStore store, MemoryQuery query, String text,
                                      int topK, boolean includeRetired, Instant now) {
        return retrieve(store, query, text, topK, includeRetired, now,
                MemoryEmbeddingProvider.hashing());
    }

    public static List<Fact> retrieve(MemoryStore store, MemoryQuery query, String text,
                                      int topK, boolean includeRetired, Instant now,
                                      MemoryEmbeddingProvider embedding) {
        if (store == null) return List.of();
        int safeTopK = Math.min(MAX_TOP_K, Math.max(1, topK));
        Instant reference = now == null ? Instant.now() : now;
        String effectiveText = text;
        if ((effectiveText == null || effectiveText.isBlank())
                && query != null && query.text() != null && !query.text().isBlank()) {
            effectiveText = query.text();
        }

        int candidateLimit = Math.min(MAX_CANDIDATES, Math.max(100, safeTopK * 20));
        MemoryQuery candidateQuery = new MemoryQuery(
                query == null ? null : query.entity(),
                query == null ? null : query.relation(),
                query == null ? null : query.asOf(),
                null,
                candidateLimit,
                query == null ? MemoryScope.global() : query.scope(),
                true);
        List<Fact> candidates = store.query(candidateQuery);
        if (candidates == null || candidates.isEmpty()) return List.of();

        List<Fact> visible = new ArrayList<>();
        for (Fact fact : candidates) {
            if (fact == null) continue;
            if (includeRetired || query == null || query.asOf() == null) {
                if (includeRetired || isActive(fact, reference)) visible.add(fact);
            } else {
                // The store already applied asOf; keep the result as-is.
                visible.add(fact);
            }
        }
        if (visible.isEmpty()) return List.of();

        List<String> terms = terms(effectiveText);
        if (terms.isEmpty()) {
            return recent(visible, safeTopK);
        }
        return ranked(visible, terms, safeTopK, reference, embedding);
    }

    private static List<Fact> ranked(List<Fact> facts, List<String> terms, int topK, Instant now,
                                     MemoryEmbeddingProvider embedding) {
        Map<String, Set<String>> tokensByFact = new HashMap<>();
        Map<String, double[]> vectorsByFact = new HashMap<>();
        Map<String, Integer> lengths = new HashMap<>();
        Map<String, Integer> documentFrequency = new HashMap<>();
        int totalLength = 0;

        for (Fact fact : facts) {
            List<String> tokens = tokens(fact.entity() + " " + fact.relation() + " "
                    + fact.value() + " " + String.join(" ", fact.tags()));
            Set<String> unique = new LinkedHashSet<>(tokens);
            tokensByFact.put(fact.factId(), unique);
            vectorsByFact.put(fact.factId(), embedding.embed(
                    fact.entity() + " " + fact.relation() + " " + fact.value()
                            + " " + String.join(" ", fact.tags())));
            lengths.put(fact.factId(), tokens.size());
            totalLength += tokens.size();
            for (String term : terms) {
                if (unique.contains(term)) documentFrequency.merge(term, 1, Integer::sum);
            }
        }

        double averageLength = facts.isEmpty() ? 1.0 : totalLength / (double) facts.size();
        double[] queryVector = embedding.embed(String.join(" ", terms));
        Map<String, Double> bm25 = new HashMap<>();
        Map<String, Double> cosine = new HashMap<>();
        boolean matched = false;
        for (Fact fact : facts) {
            Set<String> tokens = tokensByFact.getOrDefault(fact.factId(), Set.of());
            int length = lengths.getOrDefault(fact.factId(), 1);
            double lexical = 0.0;
            for (String term : terms) {
                int frequency = 0;
                for (String token : tokens) if (token.equals(term)) frequency++;
                if (frequency == 0) continue;
                matched = true;
                int df = documentFrequency.getOrDefault(term, 0);
                double idf = Math.log(1.0 + (facts.size() - df + 0.5) / (df + 0.5));
                double denominator = frequency + K1 * (1.0 - B + B * length / Math.max(1.0, averageLength));
                lexical += idf * (frequency * (K1 + 1.0)) / denominator;
            }
            double vector = MemoryEmbedding.cosine(queryVector,
                    vectorsByFact.getOrDefault(fact.factId(), new double[MemoryEmbedding.DIMENSIONS]));
            if (vector >= VECTOR_MIN) matched = true;
            bm25.put(fact.factId(), lexical);
            cosine.put(fact.factId(), vector);
        }
        if (!matched) return recent(facts, topK);

        Map<String, Integer> lexicalRank = ranks(facts, bm25);
        Map<String, Integer> vectorRank = ranks(facts, cosine);
        Map<String, Double> scores = new HashMap<>();
        for (Fact fact : facts) {
            if (bm25.getOrDefault(fact.factId(), 0.0) <= 0.0
                    && cosine.getOrDefault(fact.factId(), 0.0) < VECTOR_MIN) {
                scores.put(fact.factId(), 0.0);
                continue;
            }
            int lr = lexicalRank.getOrDefault(fact.factId(), facts.size() + 1);
            int vr = vectorRank.getOrDefault(fact.factId(), facts.size() + 1);
            double score = 1.0 / (60.0 + lr) + 1.0 / (60.0 + vr);
            score *= 0.8 + 0.2 * fact.confidence();
            score *= 1.0 / (1.0 + 0.05 * Math.max(0, fact.tier()));
            score *= recencyFactor(fact.eventTime(), now);
            scores.put(fact.factId(), score);
        }

        List<Fact> seeds = facts.stream()
                .filter(fact -> scores.getOrDefault(fact.factId(), 0.0) > 0.0)
                .sorted(Comparator.comparingDouble((Fact fact) -> scores.getOrDefault(fact.factId(), 0.0)).reversed())
                .limit(5)
                .toList();
        Map<String, List<Fact>> byEntity = new HashMap<>();
        Map<String, List<Fact>> byRelation = new HashMap<>();
        for (Fact fact : facts) {
            byEntity.computeIfAbsent(fact.entity().toLowerCase(Locale.ROOT), ignored -> new ArrayList<>()).add(fact);
            byRelation.computeIfAbsent(fact.relation().toLowerCase(Locale.ROOT), ignored -> new ArrayList<>()).add(fact);
        }
        for (Fact seed : seeds) {
            double seedScore = scores.getOrDefault(seed.factId(), 0.0);
            addGraphBoost(scores, byEntity.getOrDefault(seed.entity().toLowerCase(Locale.ROOT), List.of()),
                    seed.factId(), seedScore * 0.15);
            addGraphBoost(scores, byRelation.getOrDefault(seed.relation().toLowerCase(Locale.ROOT), List.of()),
                    seed.factId(), seedScore * 0.10);
        }

        List<Fact> ranked = facts.stream()
                .filter(fact -> scores.getOrDefault(fact.factId(), 0.0) > 0.0)
                .sorted(Comparator
                        .comparingDouble((Fact fact) -> scores.getOrDefault(fact.factId(), 0.0)).reversed()
                        .thenComparing(Comparator.comparing(Fact::eventTime).reversed())
                        .thenComparing(Fact::factId))
                .toList();
        return List.copyOf(ranked.subList(0, Math.min(topK, ranked.size())));
    }

    private static Map<String, Integer> ranks(List<Fact> facts, Map<String, Double> scores) {
        List<Fact> sorted = new ArrayList<>(facts);
        sorted.sort(Comparator.comparingDouble((Fact fact) -> scores.getOrDefault(fact.factId(), 0.0))
                .reversed().thenComparing(Comparator.comparing(Fact::eventTime).reversed())
                .thenComparing(Fact::factId));
        Map<String, Integer> ranks = new HashMap<>();
        for (int i = 0; i < sorted.size(); i++) ranks.put(sorted.get(i).factId(), i + 1);
        return ranks;
    }

    private static void addGraphBoost(Map<String, Double> scores, List<Fact> neighbors,
                                      String seedId, double boost) {
        if (boost <= 0.0) return;
        for (Fact neighbor : neighbors) {
            if (neighbor.factId().equals(seedId)) continue;
            if (!scores.containsKey(neighbor.factId())) continue;
            scores.merge(neighbor.factId(), boost, Double::sum);
        }
    }

    private static List<Fact> recent(List<Fact> facts, int topK) {
        List<Fact> sorted = new ArrayList<>(facts);
        sorted.sort(Comparator.comparing(Fact::eventTime).reversed().thenComparing(Fact::factId));
        return List.copyOf(sorted.subList(0, Math.min(topK, sorted.size())));
    }

    private static boolean isActive(Fact fact, Instant now) {
        if (fact.validFrom().isAfter(now)) return false;
        return fact.validTo() == null || fact.validTo().equals(Instant.MAX) || fact.validTo().isAfter(now);
    }

    private static double recencyFactor(Instant eventTime, Instant now) {
        if (eventTime == null || now == null || eventTime.isAfter(now)) return 1.0;
        double days = Duration.between(eventTime, now).toHours() / 24.0;
        return 1.0 + 0.05 * Math.exp(-Math.max(0.0, days) / 30.0);
    }

    private static List<String> terms(String text) {
        if (text == null || text.isBlank()) return List.of();
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String token : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_]+")) {
            if (token.length() >= 2 && !STOP_WORDS.contains(token)) result.add(token);
        }
        return List.copyOf(result);
    }

    private static List<String> tokens(String text) {
        if (text == null || text.isBlank()) return List.of();
        List<String> result = new ArrayList<>();
        for (String token : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_]+")) {
            if (token.length() >= 2) result.add(token);
        }
        return result;
    }
}
