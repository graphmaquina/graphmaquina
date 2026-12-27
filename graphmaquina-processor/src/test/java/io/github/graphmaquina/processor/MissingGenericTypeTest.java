package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies that a host builds when it inherits, from a class file, a marked method that names a generic type its
 * classpath lacks, such as one of an optional dependency of the library.
 */
class MissingGenericTypeTest {

    private static final String HOST = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphBindings;
            import io.github.graphmaquina.annotation.GraphCondition;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.PeerView;
            import io.github.graphmaquina.api.TransitionContext;
            @GraphBindings
            public final class DocActions extends lib.Reports {
                @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                    return ActionOutcome.ok();
                }
                @GraphCondition public boolean ready(Doc doc, Iterable<? extends Page> pages,
                        PeerView<Page, PageStatus, PageTransition> view) {
                    return true;
                }
            }
            """;

    @ParameterizedTest
    @ValueSource(strings = {"gone.Plain", "gone.Box<String>", "gone.Pair<String, Integer>", "gone.Box<String>[]",
        "java.util.List<gone.Box<String>>", "gone.Box<String>.Item", "gone.Box.Nested", "gone.Box.Nested[]"})
    void buildsAHostThatInheritsAMethodOverAMissingType(RenderedType type) throws IOException {
        Map<TypeName, String> library = new LinkedHashMap<>();
        library.put(new TypeName("gone.Plain"), "package gone;\npublic class Plain { }\n");
        library.put(new TypeName("gone.Box"),
                "package gone;\npublic class Box<T> { public class Item { }\n public static class Nested { } }\n");
        library.put(new TypeName("gone.Pair"), "package gone;\npublic class Pair<A, B> { }\n");
        library.put(new TypeName("lib.Reports"), """
                package lib;
                import io.github.graphmaquina.annotation.GraphHook;
                public class Reports {
                    @GraphHook
                    public void report(%s value) { }
                }
                """.formatted(type));
        Path classes = PublishedJars.classes(library, List.of());
        for (String missing : List.of("Plain", "Box", "Pair", "Box$Item", "Box$Nested")) {
            Files.delete(classes.resolve("gone/" + missing + PublishedJars.CLASS_SUFFIX));
        }
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.DOC_ACTIONS, HOST);

        Compilation.Result result = Compilation.compileTyped(sources, List.of(classes));

        assertTrue(result.success(), result.describe());
    }
}
