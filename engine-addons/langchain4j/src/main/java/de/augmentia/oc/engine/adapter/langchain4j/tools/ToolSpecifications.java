package de.augmentia.oc.engine.adapter.langchain4j.tools;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.json.Schema;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonAnyOfSchema;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonBooleanSchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonIntegerSchema;
import dev.langchain4j.model.chat.request.json.JsonNumberSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonSchemaElement;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Maps QOC tool contracts onto LangChain4j tool specifications.
 *
 * <p>The mapping is lossless for every {@link Schema} variant QOC defines:
 * optional fields become non-required properties, unions become {@code anyOf},
 * enums keep their value order. Strict mode additionally requires every
 * property (LangChain4j/OpenAI strict schemas reject optional properties) and
 * disables additional properties.</p>
 */
public final class ToolSpecifications {

    private ToolSpecifications() {
    }

    /** Builds a LC tool specification; {@code strict} is decided by the caller. */
    public static ToolSpecification toToolSpecification(ToolDefinition definition, boolean strict) {
        if (definition == null) throw new IllegalArgumentException("definition must not be null");
        return ToolSpecification.builder()
                .name(definition.effectiveName())
                .description(definition.description())
                .parameters(toJsonObjectSchema(definition.inputSchema(), strict))
                .strict(strict)
                .build();
    }

    /** Wraps non-object schemas so a tool always receives an object schema. */
    public static JsonObjectSchema toJsonObjectSchema(Schema schema, boolean strict) {
        if (schema instanceof Schema.Obj obj) {
            return objectSchema(obj, strict);
        }
        return JsonObjectSchema.builder()
                .addProperty("value", toJsonSchemaElement(schema, strict))
                .required("value")
                .build();
    }

    /** Maps one schema element; used by tests and by the object mapping. */
    public static JsonSchemaElement toJsonSchemaElement(Schema schema, boolean strict) {
        if (schema == null) return new JsonStringSchema();
        return switch (schema) {
            case Schema.Str ignored -> new JsonStringSchema();
            case Schema.Int ignored -> new JsonIntegerSchema();
            case Schema.Long ignored -> new JsonIntegerSchema();
            case Schema.Num ignored -> new JsonNumberSchema();
            case Schema.Bool ignored -> new JsonBooleanSchema();
            case Schema.Arr arr -> JsonArraySchema.builder()
                    .items(toJsonSchemaElement(arr.item(), strict))
                    .build();
            case Schema.Obj obj -> objectSchema(obj, strict);
            case Schema.Opt opt -> toJsonSchemaElement(opt.inner(), strict);
            case Schema.Enum en -> JsonEnumSchema.builder().enumValues(en.values()).build();
            case Schema.Union union -> {
                JsonAnyOfSchema.Builder builder = JsonAnyOfSchema.builder();
                for (Schema option : union.options()) {
                    builder.anyOf(toJsonSchemaElement(option, strict));
                }
                yield builder.build();
            }
            case Schema.Any ignored -> new JsonStringSchema();
        };
    }

    /**
     * Reverse mapping for tools discovered from external systems (MCP):
     * LangChain4j schema to QOC schema. Unknown elements become {@code Any}.
     */
    public static Schema toSchema(JsonSchemaElement element) {
        if (element == null) return Schema.any();
        if (element instanceof JsonStringSchema) return Schema.str();
        if (element instanceof JsonIntegerSchema) return Schema.intg();
        if (element instanceof JsonNumberSchema) return Schema.num();
        if (element instanceof JsonBooleanSchema) return Schema.bool();
        if (element instanceof JsonEnumSchema en) return Schema.enm(en.enumValues());
        if (element instanceof JsonArraySchema arr) {
            return Schema.arr(toSchema(arr.items()));
        }
        if (element instanceof JsonAnyOfSchema anyOf) {
            return Schema.union(anyOf.anyOf().stream().map(ToolSpecifications::toSchema).toList());
        }
        if (element instanceof JsonObjectSchema object) {
            Map<String, Schema> fields = new java.util.LinkedHashMap<>();
            List<String> required = object.required() == null ? List.of() : object.required();
            object.properties().forEach((name, inner) -> fields.put(name,
                    required.contains(name) ? toSchema(inner) : Schema.opt(toSchema(inner))));
            return Schema.obj(fields, Boolean.TRUE.equals(object.additionalProperties()));
        }
        return Schema.any();
    }

    private static JsonObjectSchema objectSchema(Schema.Obj obj, boolean strict) {        JsonObjectSchema.Builder builder = JsonObjectSchema.builder();
        List<String> required = new ArrayList<>();
        for (Map.Entry<String, Schema> field : obj.fields().entrySet()) {
            Schema inner = field.getValue();
            boolean optional = inner instanceof Schema.Opt;
            Schema unwrapped = optional ? ((Schema.Opt) inner).inner() : inner;
            builder.addProperty(field.getKey(), toJsonSchemaElement(unwrapped, strict));
            if (strict || !optional) required.add(field.getKey());
        }
        if (strict) {
            builder.additionalProperties(false);
        } else if (obj.additionalProperties()) {
            builder.additionalProperties(true);
        }
        return builder.required(required).build();
    }
}
