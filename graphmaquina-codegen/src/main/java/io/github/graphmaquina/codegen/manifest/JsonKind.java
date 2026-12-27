package io.github.graphmaquina.codegen.manifest;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;

/** What a document must hold where a member of it is read, printed as the refusal of anything else words it. */
@RequiredArgsConstructor
enum JsonKind {

    STRING("a string", primitive(JsonPrimitive::isString)),
    NUMBER("a number", primitive(JsonPrimitive::isNumber)),
    BOOLEAN("a boolean", primitive(JsonPrimitive::isBoolean)),
    ARRAY("an array", JsonElement::isJsonArray);

    private final String description;
    private final Predicate<JsonElement> recognizer;

    /** Whether {@code element} is of this kind. */
    boolean isOf(JsonElement element) {
        return recognizer.test(element);
    }

    private static Predicate<JsonElement> primitive(Predicate<JsonPrimitive> kind) {
        return (JsonElement element) -> element.isJsonPrimitive() && kind.test(element.getAsJsonPrimitive());
    }

    @Override
    public String toString() {
        return description;
    }
}
