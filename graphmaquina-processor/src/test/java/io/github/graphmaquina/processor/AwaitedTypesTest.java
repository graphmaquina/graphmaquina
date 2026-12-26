package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.internal.DiagnosticCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A facade or a host names a type {@link AnotherProcessor} generates in the same compilation, which javac resolves in
 * the second round. The machine compiles and runs as it does when that type is written by hand; a type no processor
 * generates is refused by javac alone.
 */
class AwaitedTypesTest {

    private static final String ACTION = "    @GraphAction public ActionOutcome publish(";

    private static final String OVERLOAD = "    public void publish(Notice notice) { }\n";

    private static final Map<String, String> NOTICE =
            Map.of("fx.Notice", "package fx;\npublic final class Notice { }\n");

    /** What a host that extends it inherits: an overload closer to what the companion passes to the condition. */
    private static final String OVERLOADS = """
            package fx.gen;
            import fx.*;
            public class Overloads {
                public String selected = "none";
                public boolean ready(Doc doc, java.util.Collection<? extends Page> pages,
                        io.github.graphmaquina.api.PeerView<Page, PageStatus, PageTransition> view) {
                    selected = "the overload";
                    return true;
                }
            }
            """;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"model | import model.Notice; | Notice", "model | import model.*; | Notice",
        "model | import model.Notice; | java.util.List<Notice>", "model | import model.Notice; | Notice[]",
        "model | import model.Notice; | java.util.List<? extends Notice>",
        "model | import model.Notice; | java.util.List<? super Notice>",
        "model | import model.Notice; | Notice.Part", "fx | '' | Notice", "model | '' | model.Notice"})
    void anOperationTakesAGeneratedType(String home, String imported, String input) {
        Map<String, String> sources = TypedFixtures.minimal();
        sources.put("fx.Docs", sources.get("fx.Docs")
                .replace("publish(Doc doc)", "publish(Doc doc, " + input + " value)")
                .replaceFirst("import static", imported + "\nimport static"));

        assertCompiles(compile(sources, Map.of(home + ".Notice", "package " + home
                + ";\npublic class Notice { public static final class Part { } }\n")));
    }

    @Test
    void anUnmarkedOverloadTakesAGeneratedType() {
        String host = TypedFixtures.minimal().get("fx.DocActions");
        for (String overloaded : List.of(host.replace(ACTION, OVERLOAD + ACTION), ended(host, OVERLOAD))) {
            assertCompiles(compile(host(overloaded), NOTICE));
        }
    }

    /** The overload is the one of a class the host extends, which hides the marked method just the same. */
    @Test
    void anUnmarkedOverloadOfASupertypeTakesAGeneratedType() {
        Map<String, String> sources = host(TypedFixtures.minimal().get("fx.DocActions")
                .replace("class DocActions", "class DocActions extends Notices"));
        sources.put("fx.Notices", "package fx;\npublic class Notices {\n" + OVERLOAD + "}\n");

        assertCompiles(compile(sources, NOTICE));
    }

    /** Nor does an overload keep the writer of the state from being found, wherever the entity declares it. */
    @Test
    void anOverloadOfAWriterTakesAGeneratedType() {
        String entity = TypedFixtures.minimal().get("fx.Doc");
        String overload = "    public void status(Notice notice) { }\n";
        String writer = "    public void status(DocStatus";
        for (String overloaded : List.of(entity.replace(writer, overload + writer), ended(entity, overload))) {
            Map<String, String> sources = TypedFixtures.minimal();
            sources.put("fx.Doc", overloaded);
            assertCompiles(compile(sources, NOTICE));
        }
    }

    /** Whether the base is written by hand or generated, the companion calls the condition its symbol names. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aHostExtendsAGeneratedType(boolean generated) throws ReflectiveOperationException {
        Map<String, String> sources = TypedFixtures.watching();
        sources.put("fx.DocActions", """
                package fx;
                import io.github.graphmaquina.annotation.*;
                import io.github.graphmaquina.api.*;
                public final class DocActions extends fx.gen.Overloads {
                    @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                    @GraphCondition public boolean ready(Doc doc, Iterable<? extends Page> pages,
                            PeerView<Page, PageStatus, PageTransition> view) {
                        selected = "the condition";
                        return true;
                    }
                }
                """);
        sources.put("fx.Scenario", """
                package fx;
                public final class Scenario {
                    public static String run() {
                        DocActions actions = new DocActions();
                        Library library = LibraryRuntime.builder(actions).build();
                        Doc doc = new Doc("doc");
                        new Page("page", doc);
                        library.docs().submit(doc);
                        library.docs().reevaluate(doc);
                        return actions.selected;
                    }
                }
                """);
        if (!generated) {
            sources.put("fx.gen.Overloads", OVERLOADS);
        }

        Compilation.Result result = compile(sources, generated ? Map.of("fx.gen.Overloads", OVERLOADS) : Map.of());

        assertCompiles(result);
        assertEquals("the condition", result.load("fx.Scenario").getMethod("run").invoke(null));
    }

    /** The marked method itself takes the generated type, which is refused as one written by hand is. */
    @Test
    void aMarkedMethodOverAGeneratedTypeIsRefusedForItsSignature() {
        Compilation.Result result = compile(host(TypedFixtures.minimal().get("fx.DocActions")
                .replace("TransitionContext<Doc, DocStatus, DocTransition> context", "Notice notice")), NOTICE);

        assertTrue(result.errors().get(0).startsWith("[" + DiagnosticCode.SG604 + "] fx.DocActions.publish does not"
                + " have the signature of an action"), result.describe());
    }

    /** Waiting for the companion of the machine, or for a type that names it, would keep it from being written. */
    @Test
    void aHostMayNameTheCompanionOfItsMachine() {
        String host = TypedFixtures.minimal().get("fx.DocActions").replace("class DocActions",
                "class DocActions implements java.util.function.Consumer<DocsRuntime>");

        assertCompiles(compile(host(ended(host, """
                    private DocsRuntime docs;
                    @Override public void accept(DocsRuntime runtime) { docs = runtime; }
                    public DocsRuntime docs() { return docs; }
                    public void publish(Doc doc, DocsRuntime runtime) { }
                """)), Map.of()));
    }

    /** The marked method is gone since the generator ran, which only the round that resolves the overload can tell. */
    @Test
    void sg604AMarkedMethodAnOverloadCouldHide() {
        Map<String, String> sources = host(TypedFixtures.minimal().get("fx.DocActions")
                .replace(ACTION, OVERLOAD + ACTION));
        Compilation.Prepared prepared = Compilation.prepare(sources);
        ManifestEdits.original(prepared, "fx.DocActions",
                (String host) -> host.replace(ACTION, ACTION.replace("publish", "print")));

        Compilation.Result result = compile(prepared, NOTICE);

        assertEquals(List.of("[" + DiagnosticCode.SG604 + "] fx.DocActionsRefs.Publish exports"
                + " fx.DocActions.publish with 1 parameters, which that type no longer declares as a graph member"),
                result.errors(), result.describe());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"fx.Docs | publish(Doc doc) | publish(Doc doc, Notice notice)",
        "fx.DocActions | @GraphAction | public void publish(Notice notice) { } @GraphAction",
        "fx.DocActions | @GraphAction public ActionOutcome | @GraphAction public Notice"})
    void aTypeNobodyGeneratesIsLeftToJavac(String declaration, String declared, String naming) {
        Map<String, String> sources = TypedFixtures.minimal();
        sources.compute(declaration, (String name, String source) -> source.replace(declared, naming));

        Compilation.Result result = compile(sources, Map.of());

        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.errors().get(0).startsWith("cannot find symbol\n  symbol:   class Notice"),
                result.describe());
    }

    /**
     * What the entity of a peer is depends on a type it extends, and what an action returns or a property holds may be
     * such a type itself, or a class that extends one.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "class Page { | class Page extends fx.gen.Base { | Iterable<? extends Page> | Iterable<? extends Noticed>",
        "Collection<Page> pages() | fx.gen.Items<Page> pages() | List<Page> pages = new ArrayList<>()"
            + " | fx.gen.Items<Page> pages = new fx.gen.Items<>()",
        "Collection<Page> pages() | Kept<Page> pages() | List<Page> pages = new ArrayList<>()"
            + " | Kept<Page> pages = new Kept<>()",
        "@GraphAction public ActionOutcome | @GraphAction public fx.gen.Stage<ActionOutcome>"
            + " | return ActionOutcome.ok() | return new fx.gen.Stage<>()",
        "@GraphAction public ActionOutcome | @GraphAction public Later<ActionOutcome>"
            + " | return ActionOutcome.ok() | return new Later<>()"})
    void aSignatureDependsOnAGeneratedType(String declared, String depending, String used, String using) {
        Map<String, String> sources = TypedFixtures.watching();
        sources.replaceAll((String name, String source) -> source.replace(declared, depending).replace(used, using));
        sources.put("fx.Noticed", "package fx;\npublic interface Noticed { }\n");
        sources.put("fx.Kept", "package fx;\npublic class Kept<T> extends fx.gen.Items<T> { }\n");
        sources.put("fx.Later", "package fx;\npublic class Later<T> extends fx.gen.Stage<T> { }\n");

        Map<String, String> depended = Map.of(
                "fx.gen.Base", "package fx.gen;\npublic class Base implements fx.Noticed { }\n",
                "fx.gen.Items", "package fx.gen;\npublic class Items<T> extends java.util.ArrayList<T> { }\n",
                "fx.gen.Stage", "package fx.gen;\npublic class Stage<T> extends"
                        + " java.util.concurrent.CompletableFuture<T> { }\n");
        Map<String, String> written = new LinkedHashMap<>(sources);
        written.putAll(depended);
        assertCompiles(compile(written, Map.of()));

        assertCompiles(compile(sources, depended));
    }

    /**
     * The companions of a machine and of its set are still written when no round brings a supertype, a misspelled one,
     * so a javac told to read the methods after an error refuses none that uses them. A field or a signature that names
     * a companion is one error more: javac resolves it before the last round.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"fx.Doc | class Doc { | class Doc extends Bse {",
        "fx.DocActions | class DocActions { | class DocActions extends Bse {"})
    void aMisspelledSupertypeKeepsNoCompanionFromBeingWritten(String declaration, String declared, String misspelled) {
        Map<String, String> sources = TypedFixtures.minimal();
        sources.compute(declaration, (String name, String source) -> source.replace(declared, misspelled));
        sources.put("fx.Library", "package fx;\n@io.github.graphmaquina.annotation.StateGraphs\n"
                + "public interface Library extends io.github.graphmaquina.api.Machines { Docs docs(); }\n");
        sources.put("fx.Uses", "package fx;\nfinal class Uses {\n    Object docs() { return DocsRuntime.class; }\n"
                + "    Object library() { return LibraryRuntime.class; }\n}\n");

        Compilation.Result result = Compilation.compileWithoutLifecycle(Compilation.prepare(sources), List.of(
                "-processor", StateGraphProcessor.class.getName(), "--should-stop=ifError=FLOW"));

        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.errors().get(0).startsWith("cannot find symbol\n  symbol: class Bse"), result.describe());
    }

    /** The minimal machine with {@code source} as the source of its host. */
    private static Map<String, String> host(String source) {
        Map<String, String> sources = TypedFixtures.minimal();
        sources.put("fx.DocActions", source);
        return sources;
    }

    /** {@code source} with {@code members} as the last ones of its type. */
    private static String ended(String source, String members) {
        return source.substring(0, source.lastIndexOf('}')) + members + "}\n";
    }

    private static Compilation.Result compile(Map<String, String> sources, Map<String, String> generated) {
        return compile(Compilation.prepare(sources), generated);
    }

    private static Compilation.Result compile(Compilation.Prepared prepared, Map<String, String> generated) {
        AnotherProcessor.generates(generated);
        return Compilation.compileWithoutLifecycle(prepared, List.of("-processor",
                StateGraphProcessor.class.getName() + "," + AnotherProcessor.class.getName()));
    }

    private static void assertCompiles(Compilation.Result result) {
        assertEquals(List.of(), result.errors(), result.describe());
        assertTrue(result.success(), result.describe());
    }
}
