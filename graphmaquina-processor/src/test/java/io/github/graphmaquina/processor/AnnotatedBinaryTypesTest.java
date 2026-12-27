package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Verifies that a host builds when it inherits a marked method from a class file whose types carry type annotations,
 * as those of Jakarta Validation are. The compiler of Java 25 gives the types of a class file with their annotations
 * and the one of Java 21 without them, so this test can only fail on the newer one; {@code TypeUsesTest} of the
 * generator covers the same reading on both.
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
        Path library = PublishedJars.classes(Map.of(new TypeName("lib.Mark"), MARK, new TypeName("lib.Watches"), """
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
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.DOC_ACTIONS, HOST);

        Compilation.Result result = Compilation.compileTyped(sources, List.of(library));

        assertTrue(result.success(), result.describe());
    }
}
