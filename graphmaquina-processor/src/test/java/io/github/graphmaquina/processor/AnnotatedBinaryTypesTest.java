package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Verifies that a host builds when it inherits a marked method from a class file whose types carry type annotations,
 * as those of Jakarta Validation are. From Java 22 on javac gives the types of a class file with their annotations, so
 * these tests tell the generator and the processor apart only on a recent JDK.
 */
class AnnotatedBinaryTypesTest {

    private static final String MARK = """
            package lib;
            @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
            public @interface Mark {}
            """;

    private static final String HOST = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphBindings;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.TransitionContext;
            @GraphBindings
            public final class DocActions extends lib.Watches<Doc, Page, PageStatus, PageTransition> {
                @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                    return ActionOutcome.ok();
                }
            }
            """;

    @Test
    void buildsAHostThatInheritsAnAnnotatedPrimitiveReturn() {
        Path library = PublishedJars.classes(Map.of("lib.Mark", MARK, "lib.Watches", """
                package lib;
                import io.github.graphmaquina.annotation.GraphCondition;
                import io.github.graphmaquina.api.PeerView;
                public class Watches<D, P, S extends Enum<S>, T extends Enum<T>> {
                    @GraphCondition
                    public @Mark boolean ready(D doc, Iterable<? extends P> pages, PeerView<P, S, T> view) {
                        return true;
                    }
                }
                """), List.of());
        Map<String, String> sources = TypedFixtures.watching();
        sources.put("fx.DocActions", HOST);

        Compilation.Result result = Compilation.compileTyped(sources, List.of(library));

        assertTrue(result.success(), result.describe());
    }
}
