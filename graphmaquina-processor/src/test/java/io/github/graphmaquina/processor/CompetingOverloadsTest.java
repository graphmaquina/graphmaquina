package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * When a companion writes the parameter type that keeps the marked overload of a watch condition selected. It does
 * where the host has another overload that takes the same arguments, and the type is then checked like any other name
 * the companion writes. It does not where no other overload takes them, so a type it need not write is no reason to
 * refuse the machine.
 *
 * <p>The marked condition takes its pages as an {@code Iterable} that carries the type annotation
 * {@code external.Tag}, and a type {@code external} of the facade's package hides the package of that name: writing
 * the parameter type there is {@code SG603}. {@link ExactInvocationTest} runs the overload a companion calls.</p>
 */
class CompetingOverloadsTest {

    private static final TypeName EXTERNAL = new TypeName("fx.external");

    /** The overload of {@link TypedFixtures#watching()} beside the marked one, up to the type it takes the pages as. */
    private static final String OTHER = "public boolean ready(Doc doc, Collection<? extends Page> pages,";

    /** A type that hides the package {@code external} from the companion of {@code fx.Docs}. */
    private static final String HIDING = "package fx;\npublic final class external { }\n";

    @Test
    void sg603TheTypeThatKeepsTheMarkedOverloadSelected() {
        Map<TypeName, String> sources = tagged(OTHER);
        sources.put(EXTERNAL, HIDING);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG603 + "] the companion DocsRuntime of fx.Docs writes external.Tag,"
                + " but in its scope external names the type fx.external, not a package: rename that type or the"
                + " package external"), result.errors(), result.describe());
    }

    @Test
    void anOverloadThatDoesNotTakeThePagesPinsNothing() {
        Map<TypeName, String> sources = tagged("public boolean ready(Doc doc, String pages,");
        sources.put(EXTERNAL, HIDING);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
    }

    /** The watching fixture with the marked condition tagged and {@code other} in place of the overload beside it. */
    private static Map<TypeName, String> tagged(String other) {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(new TypeName("external.Tag"), """
                package external;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                @Target(ElementType.TYPE_USE)
                public @interface Tag { }
                """);
        sources.put(FxTypes.DOC_ACTIONS, sources.get(FxTypes.DOC_ACTIONS)
                .replace(Fixtures.PACKAGE, Fixtures.PACKAGE + "import external.Tag;\n")
                .replace("Iterable<? extends Page> pages", "@Tag Iterable<? extends Page> pages")
                .replace(OTHER, other));
        return sources;
    }
}
