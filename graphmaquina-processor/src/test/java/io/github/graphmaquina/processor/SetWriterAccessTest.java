package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The companion of a set writes the type of a parameter of a machine's entity where an overload competes with the
 * method it calls, here the state writer. A set in another package than the machine can only do so when its package
 * can access everything that type names, however deep: a type argument, a bound, the type an array holds, or what an
 * annotation on it says. Otherwise the set is refused where it declares the machine, and what it cannot access is
 * named.
 */
class SetWriterAccessTest {

    private static final TypeName LIBRARY_RUNTIME = new TypeName("app.LibraryRuntime");

    /** The type of the parameter of the state writer. */
    record ParameterType(RenderedType type) {

        /** The one a column of a test spells. */
        static ParameterType of(String spelledText) {
            return new ParameterType(new RenderedType(spelledText));
        }
    }

    /** The supertype of the state enum. */
    record Supertype(RenderedType type) {

        /** The one a column of a test spells. */
        static Supertype of(String spelledText) {
            return new Supertype(new RenderedType(spelledText));
        }
    }

    /**
     * Each type of the writer's parameter hides one package-private type of {@code model} in another place. The
     * second column is the state enum's supertype, the same type without wildcards and annotations.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Tagged<Hidden>                                            | Tagged<Hidden>             | Hidden
            Tagged<Hidden[]>                                          | Tagged<Hidden[]>           | Hidden
            Tagged<? extends Hidden>                                  | Tagged<Hidden>             | Hidden
            Tagged<? super Hidden>                                    | Tagged<Hidden>             | Hidden
            Tagged<Outer<Hidden>.Inner>                               | Tagged<Outer<Hidden>.Inner> | Hidden
            Tagged<@Secret String>                                    | Tagged<String>             | Secret
            Tagged<@Mark(level = Level.HIGH) String>                  | Tagged<String>             | Level
            Tagged<@Mark(type = Hidden.class) String>                 | Tagged<String>             | Hidden
            Tagged<@Mark(types = {String.class, Hidden.class}) String> | Tagged<String>            | Hidden
            Tagged<@Mark(nested = @Mark.Nested(Hidden.class)) String> | Tagged<String>             | Hidden
            """)
    void sg510ASetThatCannotAccessATypeTheWritersParameterNames(ParameterType parameter, Supertype supertype,
            SimpleName hidden) {
        Compilation.Result result = Compilation.compileTyped(library(parameter, supertype));

        assertEquals(List.of("[" + DiagnosticCode.SG510 + "] pages holds model.Pages, which the companion of Library"
                + " builds with model." + hidden + ", which package app, where that companion is generated, cannot"
                + " access: make it public, or declare the set in the package of Pages"), result.errors(),
                result.describe());
        assertFalse(result.hasGenerated(LIBRARY_RUNTIME), result.describe());
    }

    /** The same writer over types the set's package can access is written with them, and compiles. */
    @Test
    void aSetThatCanAccessEveryTypeTheWritersParameterNamesWritesThem() {
        RenderedType accessible = new RenderedType("Tagged<Outer<? extends String[]>.Inner>");

        Compilation.Result result = Compilation.compileTyped(library(new ParameterType(accessible),
                new Supertype(accessible)));

        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(LIBRARY_RUNTIME).contains(
                "entity.status((model.Tagged<model.Outer<? extends java.lang.String[]>.Inner>) state)"),
                result.generated(LIBRARY_RUNTIME));
    }

    /**
     * The machine {@code model.Pages}, whose state enum implements {@code supertype} and whose entity has a state
     * writer that takes {@code parameter} beside one that takes any object, and the set {@code app.Library}, which
     * holds it.
     */
    private static Map<TypeName, String> library(ParameterType parameter, Supertype supertype) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putTypes(sources);
        sources.put(new TypeName("model.PageStatus"),
                "package model;\npublic enum PageStatus implements " + supertype.type() + " { OPEN, DONE }\n");
        sources.put(new TypeName("model.PageTransition"), "package model;\npublic enum PageTransition { FINISH }\n");
        sources.put(new TypeName("model.Page"), """
                package model;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Page {
                    @GraphProperty private PageStatus status = PageStatus.OPEN;
                    @GraphProperty public String id() { return "page"; }
                    public PageStatus status() { return status; }
                    public void status(Object value) { throw new AssertionError(value); }
                    public void status(%s value) { status = (PageStatus) value; }
                }
                """.formatted(parameter.type()));
        sources.put(new TypeName("model.Pages"), """
                package model;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import static model.PageStatus.*;
                import static model.PageTransition.*;
                @GenerateGraphApi(reasons = fx.Refusal.class)
                @PagesGraph.Definition(initial = OPEN, terminals = DONE, state = PageRefs.Status.class,
                        id = PageRefs.Id.class)
                @PagesGraph.StatePolicy(state = OPEN, otherwise = fx.Refusal.PAGE_FINISHED)
                @PagesGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                public interface Pages extends Machine<Page, PageStatus, PageTransition> { }
                """);
        sources.put(new TypeName("app.Library"), """
                package app;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                import model.Pages;
                @StateGraphs
                public interface Library extends Machines { Pages pages(); }
                """);
        return sources;
    }

    /** The types a writer's parameter is built from: three of them, Hidden, Secret and Level, are package-private. */
    private static void putTypes(Map<TypeName, String> sources) {
        sources.put(new TypeName("model.Tagged"), "package model;\npublic interface Tagged<T> { }\n");
        sources.put(new TypeName("model.Outer"), """
                package model;
                public class Outer<T> {
                    public class Inner { }
                }
                """);
        sources.put(new TypeName("model.Mark"), """
                package model;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                @Target(ElementType.TYPE_USE)
                public @interface Mark {
                    Class<?> type() default Object.class;
                    Class<?>[] types() default { };
                    Nested nested() default @Nested;
                    Level level() default Level.LOW;
                    @interface Nested { Class<?> value() default Object.class; }
                }
                """);
        sources.put(new TypeName("model.Hidden"), "package model;\ninterface Hidden { }\n");
        sources.put(new TypeName("model.Level"), "package model;\nenum Level { LOW, HIGH }\n");
        sources.put(new TypeName("model.Secret"), """
                package model;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                @Target(ElementType.TYPE_USE)
                @interface Secret { }
                """);
    }
}
