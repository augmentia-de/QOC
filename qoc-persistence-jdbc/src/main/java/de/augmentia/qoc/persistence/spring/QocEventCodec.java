package de.augmentia.qoc.persistence.spring;

import de.augmentia.oc.engine.core.event.EventCodec;
import de.augmentia.oc.engine.core.json.Json;
import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Result;
import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.Payload;
import de.augmentia.oc.engine.core.model.Seq;
import de.augmentia.oc.engine.core.model.StoredEvent;
import org.springframework.ai.session.SessionEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Translates between QOC {@link EventDraft}/{@link StoredEvent} and Spring AI
 * Session {@link SessionEvent} entries.
 *
 * <p>Every QOC domain event becomes a {@code QOC.*} session event whose payload
 * envelope is:</p>
 *
 * <pre>{@code
 * {"schema": 1, "type": "ExecutionStarted", "version": 1,
 *  "sessionId": "...", "data": "<encoded record JSON>"}
 * }</pre>
 *
 * <p>{@code data} is kept as the exact JSON text produced by the QOC
 * {@link EventCodec}, so a read returns a byte-identical record even without
 * a shared Jackson mapper. {@code type} keeps the original QOC simple name;
 * the Spring event type is derived from it (see {@link QocEventTypes}).</p>
 */
public final class QocEventCodec {

    /** Current envelope schema. Bump only with an upgrade path. */
    public static final int SCHEMA_VERSION = 1;

    public static final String KEY_SCHEMA = "schema";
    public static final String KEY_TYPE = "type";
    public static final String KEY_VERSION = "version";
    public static final String KEY_SESSION_ID = "sessionId";
    public static final String KEY_DATA = "data";

    private static final Logger LOG = Logger.getLogger(QocEventCodec.class.getName());

    private final EventCodec codec;

    public QocEventCodec(EventCodec codec) {
        if (codec == null) throw new IllegalArgumentException("codec must not be null");
        this.codec = codec;
    }

    public static QocEventCodec standard() {
        return new QocEventCodec(EventCodec.standard());
    }

    /** Encodes one draft as a Spring session event. */
    public SessionEvent encode(EventDraft draft) {
        if (draft == null) throw new IllegalArgumentException("draft must not be null");
        JsonValue data = codec.encode(draft.payload());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(KEY_SCHEMA, SCHEMA_VERSION);
        payload.put(KEY_TYPE, draft.type());
        payload.put(KEY_VERSION, draft.version());
        payload.put(KEY_SESSION_ID, draft.aggregateId());
        payload.put(KEY_DATA, Json.encode(data));
        return SessionEvent.builder()
                .id("qoc-" + draft.aggregateId() + "-" + java.util.UUID.randomUUID())
                .sessionId(draft.aggregateId())
                .type(QocEventTypes.of(draft.type()))
                .payload(payload)
                .build();
    }

    /**
     * Decodes a stored session event. Undecodable entries are skipped (the
     * same degraded read the legacy SQL journal uses) and logged.
     */
    public Optional<StoredEvent> decode(String aggregateId, long seq, SessionEvent event) {
        if (aggregateId == null || aggregateId.isBlank()) throw new IllegalArgumentException("aggregateId must not be blank");
        if (seq < 1) throw new IllegalArgumentException("seq must be >= 1");
        if (event == null) throw new IllegalArgumentException("event must not be null");
        Map<String, Object> payload = event.getPayload();
        Object typeValue = payload.get(KEY_TYPE);
        Object dataValue = payload.get(KEY_DATA);
        if (!(typeValue instanceof String type) || !(dataValue instanceof String data)) {
            LOG.warning("Skipping session event without QOC envelope: " + event.getId());
            return Optional.empty();
        }
        int version = payload.get(KEY_VERSION) instanceof Number number ? number.intValue() : 1;
        Result<JsonValue> parsed = Json.parse(data);
        if (parsed instanceof Result.Err<JsonValue> error) {
            LOG.warning("Skipping undecodable QOC event " + type + " v" + version + ": " + error.error().message());
            return Optional.empty();
        }
        Result<Payload> decoded = codec.decode(type, version, parsed.valueOrNull());
        if (decoded instanceof Result.Err<Payload> error) {
            LOG.warning("Skipping undecodable QOC event " + type + " v" + version + ": " + error.error().message());
            return Optional.empty();
        }
        return Optional.of(new StoredEvent(aggregateId, Seq.of(seq), type, version,
                decoded.valueOrNull(), event.getTimestamp()));
    }
}
