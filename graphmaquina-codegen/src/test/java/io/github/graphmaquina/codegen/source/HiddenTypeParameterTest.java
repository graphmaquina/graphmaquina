package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.name.RenderedType;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Verifies that a name a host spells like a type parameter in scope is read as javac reads it: as the member type that
 * hides the parameter, or as the parameter where none does.
 */
class HiddenTypeParameterTest {

    private static final String HOOK =
            "@io.github.graphmaquina.annotation.GraphHook public void clear(Item item) { }";

    @TempDir
    Path directory;

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            fx.Box.Item       | class Box<Item> { static class Item { } HOOK }
            fx.Items.Item     | class Box<Item> { static class Kept extends Items { HOOK } }
            fx.Items.Item     | class Box<Item> { class Kept extends Items { HOOK } }
            fx.Box.Items.Item | class Box<Item> { static class Items { static class Item { } HOOK } }
            fx.Box.Item       | class Box<Item> { class Item { } static class Kept { HOOK } }
            Item              | class Box<Item> { class Kept { HOOK } }
            Item              | class Box<Item> extends Items { HOOK }
            Item              | class Box { static class Item { } GENERIC }
            """)
    void readsTheTypeJavacReads(String type, String host) {
        List<SourceUnit> units = SourceDeclarations.parse(directory, SourceFiles.write(directory, Map.of(
                "fx.Items", "package fx; public class Items { public static class Item { } }",
                "fx.Box", "package fx; " + host.replace("HOOK", HOOK)
                        .replace("GENERIC", HOOK.replace("void", "<Item> void")))));

        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            List<MemberDescriptor> hooks = ExportDeclarations.collect(index).getFirst().candidates();
            assertEquals(List.of(List.of(new RenderedType(type))),
                    hooks.stream().map(MemberDescriptor::parameterTypes).toList());
        }
    }
}
