package de.augmentia.oc.engine.adapter.langchain4j.tools;

import de.augmentia.oc.engine.core.contract.tool.ToolDefinition;
import de.augmentia.oc.engine.core.contract.tool.ToolOptions;
import de.augmentia.oc.engine.core.json.Schema;
import de.augmentia.oc.engine.core.model.ToolName;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonAnyOfSchema;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonBooleanSchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonIntegerSchema;
import dev.langchain4j.model.chat.request.json.JsonNumberSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ToolSpecificationsTest {

    @Test
    void mapsEverySchemaVariant() {
        Schema schema = Schema.obj(Map.ofEntries(
                Map.entry("s", Schema.str()),
                Map.entry("i", Schema.intg()),
                Map.entry("l", Schema.lng()),
                Map.entry("n", Schema.num()),
                Map.entry("b", Schema.bool()),
                Map.entry("arr", Schema.arr(Schema.str())),
                Map.entry("opt", Schema.opt(Schema.str())),
                Map.entry("en", Schema.enm(List.of("a", "b"))),
                Map.entry("union", Schema.union(List.of(Schema.str(), Schema.intg()))),
                Map.entry("any", Schema.any()),
                Map.entry("nested", Schema.obj(Map.of("inner", Schema.opt(Schema.intg())), true))));

        JsonObjectSchema mapped = ToolSpecifications.toJsonObjectSchema(schema, false);

        assertThat(mapped.properties().get("s")).isInstanceOf(JsonStringSchema.class);
        assertThat(mapped.properties().get("i")).isInstanceOf(JsonIntegerSchema.class);
        assertThat(mapped.properties().get("l")).isInstanceOf(JsonIntegerSchema.class);
        assertThat(mapped.properties().get("n")).isInstanceOf(JsonNumberSchema.class);
        assertThat(mapped.properties().get("b")).isInstanceOf(JsonBooleanSchema.class);
        assertThat(mapped.properties().get("arr")).isInstanceOf(JsonArraySchema.class);
        assertThat(mapped.properties().get("opt")).isInstanceOf(JsonStringSchema.class);
        assertThat(mapped.properties().get("en")).isInstanceOf(JsonEnumSchema.class);
        assertThat(mapped.properties().get("union")).isInstanceOf(JsonAnyOfSchema.class);
        assertThat(mapped.properties().get("nested")).isInstanceOf(JsonObjectSchema.class);
        assertThat(((JsonObjectSchema) mapped.properties().get("nested")).additionalProperties()).isTrue();
        assertThat(mapped.required()).contains("s", "i", "l", "n", "b", "arr", "en", "union", "any", "nested")
                .doesNotContain("opt");
    }

    @Test
    void strictModeMakesEverythingRequiredAndClosed() {
        Schema schema = Schema.obj(Map.of("a", Schema.str(), "opt", Schema.opt(Schema.intg())));

        JsonObjectSchema mapped = ToolSpecifications.toJsonObjectSchema(schema, true);

        assertThat(mapped.required()).containsExactlyInAnyOrder("a", "opt");
        assertThat(mapped.additionalProperties()).isFalse();
    }

    @Test
    void wrapsNonObjectSchemas() {
        JsonObjectSchema mapped = ToolSpecifications.toJsonObjectSchema(Schema.str(), false);

        assertThat(mapped.properties()).containsOnlyKeys("value");
        assertThat(mapped.required()).containsExactly("value");
    }

    @Test
    void buildsToolSpecificationWithEffectiveNameAndStrictFlag() {
        ToolDefinition definition = new ToolDefinition(new ToolName("read"), "reads a file",
                Schema.obj(Map.of("path", Schema.str())), de.augmentia.oc.engine.core.model.Option.none(),
                (input, context) -> null,
                ToolOptions.defaults().withStrict(true));

        ToolSpecification specification = ToolSpecifications.toToolSpecification(definition, true);

        assertThat(specification.name()).isEqualTo("read");
        assertThat(specification.description()).isEqualTo("reads a file");
        assertThat(specification.strict()).isTrue();
        assertThat(specification.parameters().required()).containsExactly("path");
    }
}
