package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.json.JsonValue;
import de.augmentia.oc.engine.core.json.Schema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Encodes the engine's {@link Schema} subset as standard JSON Schema, as a
 * chat model expects it in a tool definition.
 */
public final class JsonSchemaWriter {

    private JsonSchemaWriter() {
    }

    public static JsonValue write(Schema schema) {
        if (schema == null) return object(Map.of());
        return switch (schema) {
            case Schema.Str s -> typed("string");
            case Schema.Int i -> typed("integer");
            case Schema.Long l -> object(Map.of("type", JsonValue.of("integer"), "format", JsonValue.of("int64")));
            case Schema.Bool b -> typed("boolean");
            case Schema.Num n -> typed("number");
            case Schema.Arr a -> object(Map.of("type", JsonValue.of("array"), "items", write(a.item())));
            case Schema.Obj o -> obj(o);
            case Schema.Opt opt -> write(opt.inner());
            case Schema.Enum e -> object(Map.of("type", JsonValue.of("string"),
                    "enum", JsonValue.of(e.values().stream().map(JsonValue::of).toList())));
            case Schema.Union u -> object(Map.of("anyOf",
                    JsonValue.of(u.options().stream().map(JsonSchemaWriter::write).toList())));
            case Schema.Any any -> object(Map.of());
        };
    }

    private static JsonValue obj(Schema.Obj schema) {
        Map<String, JsonValue> properties = new LinkedHashMap<>();
        List<JsonValue> required = new ArrayList<>();
        for (Map.Entry<String, Schema> entry : schema.fields().entrySet()) {
            properties.put(entry.getKey(), write(entry.getValue()));
            if (!(entry.getValue() instanceof Schema.Opt)) {
                required.add(JsonValue.of(entry.getKey()));
            }
        }
        Map<String, JsonValue> result = new LinkedHashMap<>();
        result.put("type", JsonValue.of("object"));
        result.put("properties", JsonValue.of(properties));
        if (!required.isEmpty()) {
            result.put("required", JsonValue.of(required));
        }
        result.put("additionalProperties", JsonValue.of(schema.additionalProperties()));
        return object(result);
    }

    private static JsonValue typed(String type) {
        return object(Map.of("type", JsonValue.of(type)));
    }

    private static JsonValue object(Map<String, JsonValue> values) {
        return new JsonValue.Obj(values);
    }
}
