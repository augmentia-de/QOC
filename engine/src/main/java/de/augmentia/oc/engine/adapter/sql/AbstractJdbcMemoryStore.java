package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.model.AnswerabilityResult;
import de.augmentia.oc.engine.core.model.Fact;
import de.augmentia.oc.engine.core.model.MemoryConflictPolicy;
import de.augmentia.oc.engine.core.model.MemoryDiff;
import de.augmentia.oc.engine.core.model.MemoryQuery;
import de.augmentia.oc.engine.core.model.MemoryRetirement;
import de.augmentia.oc.engine.core.model.MemoryScope;
import de.augmentia.oc.engine.core.port.store.MemoryStore;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Shared JDBC memory store. Persists {@link Fact} records in a {@code memory_fact}
 * table. Works for both PostgreSQL and SQLite via the dialect.
 */
public abstract class AbstractJdbcMemoryStore implements MemoryStore {

    protected final DataSource dataSource;
    protected final SqlDialect dialect;
    private final java.util.concurrent.atomic.AtomicLong versionCounter = new java.util.concurrent.atomic.AtomicLong(0);
    private final MemoryConflictPolicy conflictPolicy;

    protected AbstractJdbcMemoryStore(DataSource dataSource, SqlDialect dialect) {
        this(dataSource, dialect, MemoryConflictPolicy.RETIRE_ON_CONFLICT);
    }

    protected AbstractJdbcMemoryStore(DataSource dataSource, SqlDialect dialect,
                                      MemoryConflictPolicy conflictPolicy) {
        if (dataSource == null) throw new IllegalArgumentException("dataSource must not be null");
        if (dialect == null) throw new IllegalArgumentException("dialect must not be null");
        this.dataSource = dataSource;
        this.dialect = dialect;
        this.conflictPolicy = conflictPolicy == null
                ? MemoryConflictPolicy.RETIRE_ON_CONFLICT : conflictPolicy;
    }

    public MemoryConflictPolicy conflictPolicy() {
        return conflictPolicy;
    }

    @Override
    public void upsert(Fact fact) {
        if (fact == null) throw new IllegalArgumentException("fact must not be null");
        MemoryScope scope = fact.scope();
        String storageId = scope.storageId(fact.factId());
        Instant now = Instant.now();
        dialect.transaction(dataSource, connection -> {
            Fact previous;
            try {
                previous = readFact(connection, storageId);
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot read previous fact", e);
            }
            if (previous != null && !previous.equals(fact)) {
                recordChange(connection, previous, now);
            }
            // Conflict handling is configurable per deployment.
            if (conflictPolicy != MemoryConflictPolicy.MULTI_VALUE) {
                List<String> conflictIds = new ArrayList<>();
                try (PreparedStatement ps = connection.prepareStatement(
                        "select fact_id from memory_fact where scope_tenant = ? and scope_project = ? "
                                + "and scope_owner = ? and lower(entity) = lower(?) and lower(relation) = lower(?) "
                                + "and storage_id <> ? and (value_json is null or value_json <> ?) "
                                + "and (valid_to is null or valid_to > ?)")) {
                    ps.setString(1, scope.tenant());
                    ps.setString(2, scope.project());
                    ps.setString(3, scope.owner());
                    ps.setString(4, fact.entity());
                    ps.setString(5, fact.relation());
                    ps.setString(6, storageId);
                    ps.setString(7, toJson(fact.value()));
                    setInstant(ps, 8, now);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) conflictIds.add(rs.getString("fact_id"));
                    }
                } catch (SQLException e) {
                    throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot read conflicting facts", e);
                }
                if (conflictPolicy == MemoryConflictPolicy.REJECT && !conflictIds.isEmpty()) {
                    throw new IllegalArgumentException("memory conflict for " + fact.entity()
                            + "/" + fact.relation() + "; policy is " + conflictPolicy);
                }
                if (conflictPolicy == MemoryConflictPolicy.RETIRE_ON_CONFLICT) {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "update memory_fact set valid_to = ? where scope_tenant = ? and scope_project = ? "
                                    + "and scope_owner = ? and lower(entity) = lower(?) and lower(relation) = lower(?) "
                                    + "and storage_id <> ? and (value_json is null or value_json <> ?) "
                                    + "and (valid_to is null or valid_to > ?)")) {
                        setInstant(ps, 1, now);
                        ps.setString(2, scope.tenant());
                        ps.setString(3, scope.project());
                        ps.setString(4, scope.owner());
                        ps.setString(5, fact.entity());
                        ps.setString(6, fact.relation());
                        ps.setString(7, storageId);
                        ps.setString(8, toJson(fact.value()));
                        setInstant(ps, 9, now);
                        ps.executeUpdate();
                    } catch (SQLException e) {
                        throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot retire conflicting facts", e);
                    }
                    for (String conflictId : conflictIds) {
                        recordRetirement(connection, conflictId, scope, "conflict", fact.factId(), now);
                    }
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "insert into memory_fact (storage_id, fact_id, scope_tenant, scope_project, scope_owner, "
                            + "entity, relation, value_json, event_time, valid_from, valid_to, provenance_json, "
                            + "confidence, tier, tags_json) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                            + "on conflict (storage_id) do update set fact_id=excluded.fact_id, "
                            + "scope_tenant=excluded.scope_tenant, scope_project=excluded.scope_project, "
                            + "scope_owner=excluded.scope_owner, entity=excluded.entity, relation=excluded.relation, "
                            + "value_json=excluded.value_json, event_time=excluded.event_time, "
                            + "valid_from=excluded.valid_from, valid_to=excluded.valid_to, "
                            + "provenance_json=excluded.provenance_json, confidence=excluded.confidence, "
                            + "tier=excluded.tier, tags_json=excluded.tags_json")) {
                ps.setString(1, storageId);
                ps.setString(2, fact.factId());
                ps.setString(3, scope.tenant());
                ps.setString(4, scope.project());
                ps.setString(5, scope.owner());
                ps.setString(6, fact.entity());
                ps.setString(7, fact.relation());
                ps.setString(8, toJson(fact.value()));
                setInstant(ps, 9, fact.eventTime());
                setInstant(ps, 10, fact.validFrom());
                Instant validTo = (fact.validTo() == null || fact.validTo().equals(Instant.MAX))
                        ? null : fact.validTo();
                setInstant(ps, 11, validTo);
                ps.setString(12, toJson(fact.provenance()));
                ps.setDouble(13, fact.confidence());
                ps.setInt(14, fact.tier());
                ps.setString(15, toJson(fact.tags()));
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot upsert fact", e);
            }
            bumpVersion(connection);
            return null;
        });
        versionCounter.incrementAndGet();
    }

    @Override
    public void retire(String factId, String reason, String supersededBy) {
        retire(factId, reason, supersededBy, MemoryScope.global());
    }

    @Override
    public void retire(String factId, String reason, String supersededBy, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        dialect.transaction(dataSource, connection -> {
            Instant retiredAt = Instant.now();
            int updated;
            try (PreparedStatement ps = connection.prepareStatement(
                    "update memory_fact set valid_to = ? where storage_id = ?")) {
                setInstant(ps, 1, retiredAt);
                ps.setString(2, effectiveScope.storageId(factId));
                updated = ps.executeUpdate();
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot retire fact", e);
            }
            if (updated > 0) {
                recordRetirement(connection, factId, effectiveScope, reason, supersededBy, retiredAt);
                bumpVersion(connection);
            }
            return null;
        });
        versionCounter.incrementAndGet();
    }

    @Override
    public List<MemoryScope> scopes() {
        List<MemoryScope> scopes = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "select distinct scope_tenant, scope_project, scope_owner from memory_fact");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                scopes.add(new MemoryScope(rs.getString(1), rs.getString(2), rs.getString(3)));
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot list memory scopes", e);
        }
        return List.copyOf(scopes);
    }

    @Override
    public int purgeRetirementsBefore(Instant cutoff, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "delete from memory_retirement where scope_tenant = ? and scope_project = ? "
                             + "and scope_owner = ? and retired_at < ?")) {
            ps.setString(1, effectiveScope.tenant());
            ps.setString(2, effectiveScope.project());
            ps.setString(3, effectiveScope.owner());
            setInstant(ps, 4, cutoff);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot purge retirements", e);
        }
    }

    @Override
    public int deleteAll(MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int deleted = dialect.transaction(dataSource, connection -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "delete from memory_fact_change where scope_tenant = ? and scope_project = ? "
                            + "and scope_owner = ?")) {
                ps.setString(1, effectiveScope.tenant());
                ps.setString(2, effectiveScope.project());
                ps.setString(3, effectiveScope.owner());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot purge fact changes", e);
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "delete from memory_retirement where scope_tenant = ? and scope_project = ? "
                            + "and scope_owner = ?")) {
                ps.setString(1, effectiveScope.tenant());
                ps.setString(2, effectiveScope.project());
                ps.setString(3, effectiveScope.owner());
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot purge retirements", e);
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "delete from memory_fact where scope_tenant = ? and scope_project = ? "
                            + "and scope_owner = ?")) {
                ps.setString(1, effectiveScope.tenant());
                ps.setString(2, effectiveScope.project());
                ps.setString(3, effectiveScope.owner());
                int count = ps.executeUpdate();
                if (count > 0) bumpVersion(connection);
                return count;
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot purge facts", e);
            }
        });
        if (deleted > 0) versionCounter.incrementAndGet();
        return deleted;
    }

    @Override
    public List<MemoryRetirement> retirements(MemoryScope scope, int limit) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        int effectiveLimit = limit <= 0 ? 100 : Math.min(limit, 1_000);
        String sql = "select * from memory_retirement where scope_tenant = ? and scope_project = ? "
                + "and scope_owner = ? order by retired_at desc limit " + effectiveLimit;
        List<MemoryRetirement> out = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, effectiveScope.tenant());
            ps.setString(2, effectiveScope.project());
            ps.setString(3, effectiveScope.owner());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new MemoryRetirement(
                            rs.getString("retirement_id"),
                            rs.getString("fact_id"),
                            new MemoryScope(rs.getString("scope_tenant"), rs.getString("scope_project"),
                                    rs.getString("scope_owner")),
                            rs.getString("reason"),
                            rs.getString("superseded_by"),
                            dialect.instant(rs, "retired_at")));
                }
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot read retirements", e);
        }
        return List.copyOf(out);
    }

    @Override
    public void delete(String factId, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        String storageId = effectiveScope.storageId(factId);
        dialect.transaction(dataSource, connection -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "delete from memory_fact_change where storage_id = ?")) {
                ps.setString(1, storageId);
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot delete fact history", e);
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "delete from memory_fact where storage_id = ?")) {
                ps.setString(1, storageId);
                if (ps.executeUpdate() > 0) bumpVersion(connection);
            } catch (SQLException e) {
                throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot delete fact", e);
            }
            return null;
        });
        versionCounter.incrementAndGet();
    }

    @Override
    public long version() {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "select version from memory_version where id = 1");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) return rs.getLong(1);
        } catch (SQLException e) {
            // Keep the local counter as a best-effort fallback for old schemas.
        }
        return versionCounter.get();
    }

    @Override
    public List<Fact> query(MemoryQuery query) {
        MemoryQuery effective = query == null
                ? new MemoryQuery(null, null, null, null, 20)
                : query;
        MemoryScope scope = effective.scope();
        StringBuilder sql = new StringBuilder(
                "select * from memory_fact where scope_tenant = ? and scope_project = ? and scope_owner = ?");
        List<Object> params = new ArrayList<>();
        params.add(scope.tenant());
        params.add(scope.project());
        params.add(scope.owner());

        if (effective.entity() != null && !effective.entity().isBlank()) {
            sql.append(" and lower(entity) = lower(?)");
            params.add(effective.entity());
        }
        if (effective.relation() != null && !effective.relation().isBlank()) {
            sql.append(" and lower(relation) = lower(?)");
            params.add(effective.relation());
        }
        if (effective.asOf() != null) {
            sql.append(" and valid_from <= ? and (valid_to is null or valid_to >= ?)");
            params.add(effective.asOf());
            params.add(effective.asOf());
        } else if (!effective.includeRetired()) {
            sql.append(" and (valid_to is null or valid_to > ?)");
            params.add(Instant.now());
        }
        if (effective.text() != null && !effective.text().isBlank()) {
            sql.append(" and (lower(entity) like ? or lower(relation) like ? or lower(value_json) like ?)");
            String like = "%" + effective.text().toLowerCase() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" order by event_time desc limit ").append(effective.limit());

        List<Fact> out = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                Object parameter = params.get(i);
                if (parameter instanceof Instant instant) setInstant(ps, i + 1, instant);
                else if (parameter instanceof Timestamp timestamp) ps.setTimestamp(i + 1, timestamp);
                else if (parameter instanceof String text) ps.setString(i + 1, text);
                else if (parameter instanceof Integer number) ps.setInt(i + 1, number);
                else if (parameter instanceof Double number) ps.setDouble(i + 1, number);
                else ps.setObject(i + 1, parameter);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapRow(rs));
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot query facts", e);
        }
        return List.copyOf(out);
    }

    @Override
    public java.util.Optional<Fact> asOf(String entity, String relation, Instant instant) {
        return asOf(entity, relation, instant, MemoryScope.global());
    }

    @Override
    public java.util.Optional<Fact> asOf(String entity, String relation, Instant instant, MemoryScope scope) {
        if (entity == null || relation == null || instant == null) return java.util.Optional.empty();
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        String sql = "select * from memory_fact where scope_tenant = ? and scope_project = ? and scope_owner = ? "
                + "and lower(entity)=lower(?) and lower(relation)=lower(?) "
                + "and valid_from <= ? and (valid_to is null or valid_to >= ?) "
                + "order by valid_from desc, event_time desc limit 1";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, effectiveScope.tenant());
            ps.setString(2, effectiveScope.project());
            ps.setString(3, effectiveScope.owner());
            ps.setString(4, entity);
            ps.setString(5, relation);
            setInstant(ps, 6, instant);
            setInstant(ps, 7, instant);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return java.util.Optional.of(mapRow(rs));
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot read fact asOf", e);
        }
        return java.util.Optional.empty();
    }

    @Override
    public MemoryDiff diff(Instant since) {
        return diff(since, MemoryScope.global());
    }

    @Override
    public MemoryDiff diff(Instant since, MemoryScope scope) {
        MemoryScope effectiveScope = scope == null ? MemoryScope.global() : scope;
        List<Fact> added = new ArrayList<>();
        List<Fact> retired = new ArrayList<>();
        List<Fact> changed = new ArrayList<>();
        Instant now = Instant.now();
        for (Fact fact : query(new MemoryQuery(null, null, null, null, Integer.MAX_VALUE,
                effectiveScope, true))) {
            if (fact.eventTime().isAfter(since)) added.add(fact);
            if (fact.validTo() != null && !fact.validTo().equals(Instant.MAX)
                    && fact.validTo().isAfter(since) && fact.validTo().isBefore(now)) {
                retired.add(fact);
            }
        }
        String changeSql = "select * from memory_fact_change where scope_tenant = ? "
                + "and scope_project = ? and scope_owner = ? and changed_at > ? "
                + "order by changed_at desc";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(changeSql)) {
            ps.setString(1, effectiveScope.tenant());
            ps.setString(2, effectiveScope.project());
            ps.setString(3, effectiveScope.owner());
            setInstant(ps, 4, since);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) changed.add(mapRow(rs));
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot read fact changes", e);
        }
        return new MemoryDiff(since, added, retired, changed);
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question) {
        return checkAnswerable(question, MemoryScope.global());
    }

    @Override
    public AnswerabilityResult checkAnswerable(String question, MemoryScope scope) {
        if (question == null || question.isBlank()) {
            return new AnswerabilityResult(true, List.of(), List.of(), "");
        }
        List<Fact> facts = query(new MemoryQuery(null, null, null, null, 1_000,
                scope == null ? MemoryScope.global() : scope, false));
        String[] tokens = question.toLowerCase().split("\\W+");
        List<String> entities = facts.stream().map(Fact::entity).distinct().collect(Collectors.toList());
        List<String> missing = new ArrayList<>();
        for (String token : tokens) {
            if (token.length() < 3) continue;
            boolean found = entities.stream().anyMatch(entity -> entity.toLowerCase().contains(token));
            if (!found) missing.add(token);
        }
        boolean answerable = !facts.isEmpty() && missing.size() < tokens.length;
        return new AnswerabilityResult(answerable, missing, List.of(),
                answerable ? "" : "insufficient facts");
    }

    private Fact readFact(Connection connection, String storageId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "select * from memory_fact where storage_id = ?")) {
            ps.setString(1, storageId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapRow(rs) : null;
            }
        }
    }

    private void recordChange(Connection connection, Fact fact, Instant changedAt) {
        try (PreparedStatement ps = connection.prepareStatement(
                "insert into memory_fact_change (change_id, fact_id, storage_id, scope_tenant, "
                        + "scope_project, scope_owner, entity, relation, value_json, event_time, "
                        + "valid_from, valid_to, provenance_json, confidence, tier, tags_json, changed_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, "chg_" + java.util.UUID.randomUUID().toString().replace("-", ""));
            ps.setString(2, fact.factId());
            ps.setString(3, fact.scope().storageId(fact.factId()));
            ps.setString(4, fact.scope().tenant());
            ps.setString(5, fact.scope().project());
            ps.setString(6, fact.scope().owner());
            ps.setString(7, fact.entity());
            ps.setString(8, fact.relation());
            ps.setString(9, toJson(fact.value()));
            setInstant(ps, 10, fact.eventTime());
            setInstant(ps, 11, fact.validFrom());
            Instant validTo = fact.validTo() == null || fact.validTo().equals(Instant.MAX)
                    ? null : fact.validTo();
            setInstant(ps, 12, validTo);
            ps.setString(13, toJson(fact.provenance()));
            ps.setDouble(14, fact.confidence());
            ps.setInt(15, fact.tier());
            ps.setString(16, toJson(fact.tags()));
            setInstant(ps, 17, changedAt);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot record fact change", e);
        }
    }

    private void bumpVersion(Connection connection) {
        try (PreparedStatement ps = connection.prepareStatement(
                "update memory_version set version = version + 1 where id = 1")) {
            if (ps.executeUpdate() == 0) {
                try (PreparedStatement insert = connection.prepareStatement(
                        "insert into memory_version (id, version) values (1, 1)")) {
                    insert.executeUpdate();
                }
            }
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot bump memory version", e);
        }
        versionCounter.incrementAndGet();
    }

    private void recordRetirement(Connection connection, String factId, MemoryScope scope,
                                  String reason, String supersededBy, Instant retiredAt) {
        try (PreparedStatement ps = connection.prepareStatement(
                "insert into memory_retirement (retirement_id, storage_id, fact_id, scope_tenant, "
                        + "scope_project, scope_owner, reason, superseded_by, retired_at) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, "ret_" + java.util.UUID.randomUUID().toString().replace("-", ""));
            ps.setString(2, scope.storageId(factId));
            ps.setString(3, factId);
            ps.setString(4, scope.tenant());
            ps.setString(5, scope.project());
            ps.setString(6, scope.owner());
            ps.setString(7, reason == null ? "" : reason);
            ps.setString(8, supersededBy == null ? "" : supersededBy);
            setInstant(ps, 9, retiredAt);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new de.augmentia.oc.engine.core.error.StoreFailure("cannot record retirement", e);
        }
    }

    private void setInstant(PreparedStatement ps, int idx, Instant instant) throws SQLException {
        dialect.setInstant(ps, idx, instant);
    }

    private Fact mapRow(ResultSet rs) throws SQLException {
        Instant validTo = dialect.instant(rs, "valid_to");
        if (validTo == null) validTo = Instant.MAX;
        return new Fact(
                rs.getString("fact_id"),
                rs.getString("entity"),
                rs.getString("relation"),
                fromJson(rs.getString("value_json")),
                dialect.instant(rs, "event_time"),
                dialect.instant(rs, "valid_from"),
                validTo,
                fromJsonList(rs.getString("provenance_json")),
                rs.getDouble("confidence"),
                rs.getInt("tier"),
                new MemoryScope(rs.getString("scope_tenant"), rs.getString("scope_project"),
                        rs.getString("scope_owner")),
                fromJsonList(rs.getString("tags_json")));
    }

    private static String toJson(Object value) {
        try {
            return Json.encode(de.augmentia.oc.engine.core.json.JsonValues.fromJava(value));
        } catch (Exception e) {
            return "\"" + String.valueOf(value) + "\"";
        }
    }

    private static Object fromJson(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            de.augmentia.oc.engine.core.json.Result<de.augmentia.oc.engine.core.json.JsonValue> parsed =
                    de.augmentia.oc.engine.core.json.Json.parse(json);
            if (parsed instanceof de.augmentia.oc.engine.core.json.Result.Ok ok) {
                return de.augmentia.oc.engine.core.json.JsonValues.toJava(
                        (de.augmentia.oc.engine.core.json.JsonValue) ok.value());
            }
            return json;
        } catch (Exception e) {
            return json;
        }
    }

    private static List<String> fromJsonList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            de.augmentia.oc.engine.core.json.Result<de.augmentia.oc.engine.core.json.JsonValue> parsed =
                    de.augmentia.oc.engine.core.json.Json.parse(json);
            Object decoded = parsed.valueOrNull() == null ? null
                    : de.augmentia.oc.engine.core.json.JsonValues.toJava(
                    (de.augmentia.oc.engine.core.json.JsonValue) parsed.valueOrNull());
            if (decoded instanceof List<?> list) {
                return list.stream().map(String::valueOf).collect(Collectors.toList());
            }
            return List.of();
        } catch (Exception e) {
            return List.of();
        }
    }
}
