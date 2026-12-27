package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies that a host or a machine builds when a member type in its body, or in the one around its base, is named like
 * a type parameter in scope there, which javac reads as the member type.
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
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(new TypeName("fx.Items"), "package fx;\npublic class Items { public static class Item { } }\n");
        sources.put(new TypeName("fx.Box"),
                "package fx;\nimport io.github.graphmaquina.annotation.GraphHook;\n" + host + "\n");

        Compilation.Result result = Compilation.compileTyped(sources, List.of());

        assertTrue(result.success(), result.describe());
    }

    /** The same for the types a facade inherits from a base in the body of a generic type. */
    @ParameterizedTest
    @ValueSource(strings = {"Any", "Change"})
    void buildsAMachineWhoseBaseNamesAMemberTypeThatShadowsATypeParameter(TypeParameterName parameter) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.replaceAll((TypeName type, String source) -> source
                .replace("extends " + FacadeTexts.DOCS_MACHINE, "extends Bases.Base")
                .replace("fx.DocTransition.*", "fx.Bases.Change.*").replace("DocTransition>", "Bases.Change>"));
        sources.put(new TypeName("fx.Bases"), """
                package fx;
                import io.github.graphmaquina.api.Machine;
                public class Bases<%s> {
                    public enum Change { PUBLISH }
                    public interface Base extends Machine<Doc, DocStatus, Change> { }
                }
                """.formatted(parameter));

        Compilation.Result result = Compilation.compileTyped(sources, List.of());

        assertTrue(result.success(), result.describe());
    }
}
