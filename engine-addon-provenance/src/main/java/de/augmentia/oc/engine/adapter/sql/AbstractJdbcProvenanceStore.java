package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.JsonValues;
import de.augmentia.oc.engine.core.model.ContextBlockRef;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.ProvenanceRecord;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.model.SourceRef;
import de.augmentia.oc.engine.core.port.store.ProvenanceStore;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public abstract class AbstractJdbcProvenanceStore implements ProvenanceStore {

    protected final DataSource dataSource;
    protected final SqlDialect dialect;

    protected AbstractJdbcProvenanceStore(DataSource dataSource, SqlDialect dialect) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource must not be null");
        if (dialect == null) throw new IllegalArgumentException("dialect must not be null");
        this.dataSource = dataSource;
        this.dialect = dialect;
    }

    @Override
    public void append(SessionId sessionId, ProvenanceRecord record) {
        if (sessionId == null || record == null) return;
        dialect.transaction(dataSource, connection -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "insert into provenance_record (session_id, assistant_message_id, context_blocks_json, tool_result_ids_json, sources_json, model_ref, prompt_hash, created_at) " +
                            "values (?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, sessionId.value());
                ps.setString(2, record.assistantMessageId().value());
                ps.setString(3, Json.encode(JsonValues.fromJava(contextBlocksToMap(record.contextBlocks()))));
                ps.setString(4, Json.encode(JsonValues.fromJava(record.toolResultIds())));
                ps.setString(5, Json.encode(JsonValues.fromJava(sourcesToMap(record.sources()))));
                ps.setString(6, record.model().isPresent() ? record.model().orElseThrow().toString() : null);
                ps.setString(7, record.promptHash());
                dialect.setInstant(ps, 8, record.createdAt());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot append provenance", e);
            }
            return null;
        });
    }

    @Override
    public List<ProvenanceRecord> byMessage(SessionId sessionId, MessageId assistantMessageId) {
        List<ProvenanceRecord> out = new ArrayList<>();
        String sql = "select * from provenance_record where session_id = ? and assistant_message_id = ? order by created_at desc";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, sessionId.value());
            ps.setString(2, assistantMessageId.value());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapRow(rs));
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot read provenance", e);
        }
        return List.copyOf(out);
    }

    @Override
    public List<ProvenanceRecord> bySession(SessionId sessionId, int limit) {
        List<ProvenanceRecord> out = new ArrayList<>();
        int lim = limit > 0 ? limit : 50;
        String sql = "select * from provenance_record where session_id = ? order by created_at desc limit " + lim;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, sessionId.value());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapRow(rs));
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot read provenance", e);
        }
        return List.copyOf(out);
    }

    @Override
    public void deleteBySession(SessionId sessionId) {
        if (sessionId == null) return;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "delete from provenance_record where session_id = ?")) {
            ps.setString(1, sessionId.value());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure(
                    "cannot delete provenance", e);
        }
    }

    private ProvenanceRecord mapRow(ResultSet rs) throws SQLException {
        String ctxJson = rs.getString("context_blocks_json");
        String toolJson = rs.getString("tool_result_ids_json");
        String srcJson = rs.getString("sources_json");
        String modelStr = rs.getString("model_ref");
        Instant created = dialect.instant(rs, "created_at");
        if (created == null) created = Instant.now();
        return new ProvenanceRecord(
                MessageId.parse(rs.getString("assistant_message_id")),
                parseContextBlocks(ctxJson),
                parseStringList(toolJson),
                parseSources(srcJson),
                Option.none(),
                rs.getString("prompt_hash"),
                created);
    }

    // --- helpers ---

    private static java.util.Map<String, Object> contextBlocksToMap(List<ContextBlockRef> blocks) {
        List<java.util.Map<String, Object>> list = new ArrayList<>();
        if (blocks != null) {
            for (ContextBlockRef b : blocks) {
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("blockType", b.blockType());
                m.put("id", b.id());
                m.put("source", b.source());
                list.add(m);
            }
        }
        return java.util.Map.of("blocks", list);
    }

    private static java.util.Map<String, Object> sourcesToMap(List<SourceRef> sources) {
        List<java.util.Map<String, Object>> list = new ArrayList<>();
        if (sources != null) {
            for (SourceRef s : sources) {
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("uri", s.uri());
                m.put("hash", s.hash());
                m.put("mimeType", s.mimeType());
                list.add(m);
            }
        }
        return java.util.Map.of("sources", list);
    }

    private static List<ContextBlockRef> parseContextBlocks(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            Object decoded = JsonValues.toJava(Json.parse(json).valueOrNull());
            if (decoded instanceof Map<?, ?> rawM) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) rawM;
                Object blocks = m.get("blocks");
                if (blocks instanceof List<?> list) {
                    List<ContextBlockRef> out = new ArrayList<>();
                    for (Object item : list) {
                        if (item instanceof Map<?, ?> rawBm) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> bm = (Map<String, Object>) rawBm;
                            out.add(new ContextBlockRef(
                                    String.valueOf(bm.getOrDefault("blockType", "")),
                                    String.valueOf(bm.getOrDefault("id", "")),
                                    String.valueOf(bm.getOrDefault("source", ""))));
                        }
                    }
                    return List.copyOf(out);
                }
            }
        } catch (Exception e) { /* ignore */ }
        return List.of();
    }

    private static List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            Object decoded = JsonValues.toJava(Json.parse(json).valueOrNull());
            if (decoded instanceof Map<?, ?> rawM) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) rawM;
                Object list = m.get("list");
                if (list instanceof List<?> l) {
                    return l.stream().map(String::valueOf).collect(java.util.stream.Collectors.toList());
                }
            }
            if (decoded instanceof List<?> l) {
                return l.stream().map(String::valueOf).collect(java.util.stream.Collectors.toList());
            }
        } catch (Exception e) { /* ignore */ }
        return List.of();
    }

    private static List<SourceRef> parseSources(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            Object decoded = JsonValues.toJava(Json.parse(json).valueOrNull());
            if (decoded instanceof Map<?, ?> rawM) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) rawM;
                Object sources = m.get("sources");
                if (sources instanceof List<?> list) {
                    List<SourceRef> out = new ArrayList<>();
                    for (Object item : list) {
                        if (item instanceof Map<?, ?> rawSm) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> sm = (Map<String, Object>) rawSm;
                            out.add(new SourceRef(
                                    String.valueOf(sm.getOrDefault("uri", "")),
                                    String.valueOf(sm.getOrDefault("hash", "")),
                                    String.valueOf(sm.getOrDefault("mimeType", ""))));
                        }
                    }
                    return List.copyOf(out);
                }
            }
        } catch (Exception e) { /* ignore */ }
        return List.of();
    }
}