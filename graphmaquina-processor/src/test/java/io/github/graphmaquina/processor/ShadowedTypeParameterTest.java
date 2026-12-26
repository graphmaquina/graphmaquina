package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies that a host builds when a member type in its body is named like a type parameter in scope there, which javac
 * reads as the member type.
 */
class ShadowedTypeParameterTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "public class Box<Item> { public static class Item { } @GraphHook public void clear(Item item) { } }",
        "public class Box<Item> { public static class Kept extends Items {"
                + " @GraphHook public void clear(Item item) { } } }",
        "public class Box<Item> { public class Kept extends Items {"
                + " @GraphHook public void clear(Item item) { } } }",
        // The type parameter keeps its name: before an inherited member type of its own class, and in a method.
        "public class Box<Item> extends Items { @GraphHook public void clear(Item item) { } }",
        "public class Box { public static class Item { } @GraphHook public <Item> void clear(Item item) { } }",
        // The same hosts with a type parameter of another name.
        "public class Box<Any> { public static class Item { } @GraphHook public void clear(Item item) { } }",
        "public class Box<Any> { public static class Kept extends Items {"
                + " @GraphHook public void clear(Item item) { } } }",
        "public class Box<Any> { public class Kept extends Items {"
                + " @GraphHook public void clear(Item item) { } } }"})
    void buildsAHostWhoseMemberTypeShadowsATypeParameter(String host) {
        Map<String, String> sources = TypedFixtures.watching();
        sources.put("fx.Items", "package fx;\npublic class Items { public static class Item { } }\n");
        sources.put("fx.Box", "package fx;\nimport io.github.graphmaquina.annotation.GraphHook;\n" + host + "\n");

        Compilation.Result result = Compilation.compileTyped(sources, List.of());

        assertTrue(result.success(), result.describe());
    }
}
