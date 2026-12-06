package de.augmentia.oc.engine.core;
import de.augmentia.oc.engine.core.json.*;
import de.augmentia.oc.engine.core.pattern.Wildcard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JsonParseErrorTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "\"abc",
            "\"a\\q\"",
            "\"\\u12\"",
            "1.2.3",
            "{\"a\" 1}",
            "{\"a\":1 \"b\":2}",
            "[1,2",
            "{\"a\":1}x",
            "   "
    })
    void malformedInputIsRejected(String input) {
        assertThat(Json.parse(input)).isInstanceOf(Result.Err.class);
    }

    @Test
    void badLiteral() {
        assertThat(Json.parse("tru")).isInstanceOf(Result.Err.class);
        assertThat(Json.parse("nul")).isInstanceOf(Result.Err.class);
        assertThat(Json.parse("fals")).isInstanceOf(Result.Err.class);
    }

    @Test
    void decodeNullValue() {
        Result<JsonValue> r = Json.decode("null", Schema.str());
        assertThat(r).isInstanceOf(Result.Err.class);
    }

    @Test
    void decodeWrongType() {
        assertThat(Json.decode("true", Schema.str())).isInstanceOf(Result.Err.class);
        assertThat(Json.decode("\"x\"", Schema.intg())).isInstanceOf(Result.Err.class);
        assertThat(Json.decode("\"x\"", Schema.lng())).isInstanceOf(Result.Err.class);
        assertThat(Json.decode("\"x\"", Schema.bool())).isInstanceOf(Result.Err.class);
        assertThat(Json.decode("\"x\"", Schema.num())).isInstanceOf(Result.Err.class);
        assertThat(Json.decode("1", Schema.arr(Schema.intg()))).isInstanceOf(Result.Err.class);
        assertThat(Json.decode("1", Schema.obj(Map.of()))).isInstanceOf(Result.Err.class);
    }

    @Test
    void decodeEnumAndUnionNone() {
        assertThat(Json.decode("\"z\"", Schema.enm(List.of("a", "b")))).isInstanceOf(Result.Err.class);
        assertThat(Json.decode("true", Schema.union(List.of(Schema.str(), Schema.intg())))).isInstanceOf(Result.Err.class);
    }

    @Test
    void wildcardNull() {
        assertThat(Wildcard.match(null, "a")).isFalse();
        assertThat(Wildcard.match("a", null)).isFalse();
        assertThat(Wildcard.matches("a", "*")).isTrue();
    }

    @Test
    void wildcardWindowsFlagSmoke() {
        // just ensure no exception
        assertThat(Wildcard.match("GIT", "git")).isFalse(); // linux case-sensitive
    }
}