package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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

    /** A piece of the source of a fixture. */
    record Written(String pieceSource) {

        /** {@code source} with {@code other} wherever it writes this piece. */
        private String replacedIn(String source, Replacement other) {
            return source.replace(pieceSource, other.pieceSource);
        }
    }

    /** What a test writes in place of a piece of a fixture. */
    record Replacement(String pieceSource) { }

    /** The declarations of some members. */
    private record Members(String membersSource) {

        /** {@code source} with these members as the last ones of its type. */
        private String atTheEndOf(String source) {
            return source.substring(0, source.lastIndexOf('}')) + membersSource + "}\n";
        }
    }

    private static final TypeName USES = new TypeName("app.Uses");
    private static final TypeName FIRST = new TypeName("fx.First");

    private static final String ACTION = "    @GraphAction public ActionOutcome publish(";

    private static final String OVERLOAD = "    public void publish(Notice notice) { }\n";

    private static final Map<TypeName, String> NOTICE = Map.of(FxTypes.NOTICE, Fixtures.NOTICE);

    private static final String NOTICE_CLASS = "package fx;\npublic class Notice { }\n";

    private static final List<String> BOTH_PROCESSORS =
            Compilation.processors(StateGraphProcessor.class, AnotherProcessor.class);

    /** A host that extends {@link Fixtures#OVERLOADS}: the companion has to tell its condition from that overload. */
    private static final String OVERLOADED = """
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
            """;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"model | import model.Notice; | Notice", "model | import model.*; | Notice",
        "model | import model.Notice; | java.util.List<Notice>", "model | import model.Notice; | Notice[]",
        "model | import model.Notice; | java.util.List<? extends Notice>",
        "model | import model.Notice; | java.util.List<? super Notice>",
        "model | import model.Notice; | Notice.Part", "fx | '' | Notice", "model | '' | model.Notice"})
    void anOperationTakesAGeneratedType(PackageName home, String imported, RenderedType input) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS, Fixtures.importing(imported + "\n", sources.get(FxTypes.DOCS)
                .replace(FacadeTexts.PUBLISH_OPERATION, FacadeTexts.publishTaking(input))));

        assertCompiles(compile(sources, Map.of(home.type(FxTypes.NOTICE.simpleName()), "package " + home
                + ";\npublic class Notice { public static final class Part { } }\n")));
    }

    @Test
    void anUnmarkedOverloadTakesAGeneratedType() {
        String host = TypedFixtures.minimal().get(FxTypes.DOC_ACTIONS);
        for (String overloaded : List.of(host.replace(ACTION, OVERLOAD + ACTION),
                new Members(OVERLOAD).atTheEndOf(host))) {
            assertCompiles(compile(host(overloaded), NOTICE));
        }
    }

    /** The overload is the one of a class the host extends, which hides the marked method just the same. */
    @Test
    void anUnmarkedOverloadOfASupertypeTakesAGeneratedType() {
        Map<TypeName, String> sources = host(hostDeclaredWith("extends Notices"));
        sources.put(FxTypes.NOTICES, "package fx;\npublic class Notices {\n" + OVERLOAD + "}\n");

        assertCompiles(compile(sources, NOTICE));
    }

    /** Nor does an overload keep the writer of the state from being found, wherever the entity declares it. */
    @Test
    void anOverloadOfAWriterTakesAGeneratedType() {
        String entity = TypedFixtures.minimal().get(FxTypes.DOC);
        String overload = "    public void status(Notice notice) { }\n";
        String writer = "    public void status(DocStatus";
        for (String overloaded : List.of(entity.replace(writer, overload + writer),
                new Members(overload).atTheEndOf(entity))) {
            Map<TypeName, String> sources = TypedFixtures.minimal();
            sources.put(FxTypes.DOC, overloaded);
            assertCompiles(compile(sources, NOTICE));
        }
    }

    /** Whether the base is written by hand or generated, the companion calls the condition its symbol names. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aHostExtendsAGeneratedType(boolean generated) throws ReflectiveOperationException {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.DOC_ACTIONS, OVERLOADED);
        sources.put(FxTypes.SCENARIO, Fixtures.WATCH_SCENARIO);
        if (!generated) {
            sources.put(FxTypes.OVERLOADS, Fixtures.OVERLOADS);
        }

        Compilation.Result result = compile(sources,
                generated ? Map.of(FxTypes.OVERLOADS, Fixtures.OVERLOADS) : Map.of());

        assertCompiles(result);
        assertEquals("the condition", result.run(FxTypes.SCENARIO));
    }

    /** The marked method itself takes the generated type, which is refused as one written by hand is. */
    @Test
    void aMarkedMethodOverAGeneratedTypeIsRefusedForItsSignature() {
        Compilation.Result result = compile(host(TypedFixtures.minimal().get(FxTypes.DOC_ACTIONS)
                .replace("TransitionContext<Doc, DocStatus, DocTransition> context", "Notice notice")), NOTICE);

        assertTrue(result.errors().get(0).startsWith("[" + DiagnosticCode.SG604 + "] fx.DocActions.publish does not"
                + " have the signature of an action"), result.describe());
    }

    /** Waiting for the companion of the machine, or for a type that names it, would keep it from being written. */
    @Test
    void aHostMayNameTheCompanionOfItsMachine() {
        String host = hostDeclaredWith("implements java.util.function.Consumer<DocsRuntime>");

        assertCompiles(compile(host(new Members("""
                    private DocsRuntime docs;
                    @Override public void accept(DocsRuntime runtime) { docs = runtime; }
                    public DocsRuntime docs() { return docs; }
                    public void publish(Doc doc, DocsRuntime runtime) { }
                """).atTheEndOf(host)), Map.of()));
    }

    /** The marked method is gone since the generator ran, which only the round that resolves the overload can tell. */
    @ParameterizedTest
    @ValueSource(strings = {"java.lang.Object", "fx.DocsRuntime"})
    void sg604AMarkedMethodAnOverloadCouldHide(TypeName awaited) {
        Map<TypeName, String> sources = host(TypedFixtures.minimal().get(FxTypes.DOC_ACTIONS)
                .replace(ACTION, OVERLOAD + ACTION));
        Compilation.Prepared prepared = Compilation.prepare(sources);
        ManifestEdits.original(prepared, FxTypes.DOC_ACTIONS,
                (String host) -> host.replace(ACTION, ACTION.replace("publish", "print")));

        AnotherProcessor.generates(Map.of());
        AnotherProcessor.generatesAfter(awaited, FxTypes.NOTICE, Fixtures.NOTICE);

        Compilation.Result result = compile(prepared);

        assertEquals(List.of("[" + DiagnosticCode.SG604 + "] fx.DocActionsRefs.Publish exports"
                + " fx.DocActions.publish with 1 parameters, which that type no longer declares as a graph member"),
                result.errors(), result.describe());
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
    void aSignatureDependsOnAGeneratedType(Written declared, Replacement depending, Written used, Replacement using) {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.replaceAll((TypeName name, String source) ->
                used.replacedIn(declared.replacedIn(source, depending), using));
        sources.put(new TypeName("fx.Noticed"), "package fx;\npublic interface Noticed { }\n");
        sources.put(new TypeName("fx.Kept"), "package fx;\npublic class Kept<T> extends fx.gen.Items<T> { }\n");
        sources.put(new TypeName("fx.Later"), "package fx;\npublic class Later<T> extends fx.gen.Stage<T> { }\n");

        Map<TypeName, String> depended = Map.of(
                new TypeName("fx.gen.Base"), "package fx.gen;\npublic class Base implements fx.Noticed { }\n",
                new TypeName("fx.gen.Items"),
                "package fx.gen;\npublic class Items<T> extends java.util.ArrayList<T> { }\n",
                new TypeName("fx.gen.Stage"), "package fx.gen;\npublic class Stage<T> extends"
                        + " java.util.concurrent.CompletableFuture<T> { }\n");
        Map<TypeName, String> written = new LinkedHashMap<>(sources);
        written.putAll(depended);
        assertCompiles(compile(written, Map.of()));

        assertCompiles(compile(sources, depended));
    }

    /** The generated type names another one, which its processor generates only once it sees the first. */
    @Test
    void aGeneratedTypeComesAfterAnother() {
        Map<TypeName, String> sources = host(hostDeclaredWith("extends Second"));
        sources.put(USES, "package app;\nfinal class Uses {\n    fx.DocsRuntime docs;\n}\n");
        Compilation.Prepared prepared = Compilation.prepare(sources);
        AnotherProcessor.generates(Map.of(FIRST, "package fx;\npublic class First { }\n"));
        AnotherProcessor.generatesAfter(FIRST, new TypeName("fx.Second"), "package fx;\npublic class Second { }\n");

        assertCompiles(compile(prepared));
    }

    /**
     * A type no processor generates, a misspelled one, is refused by javac where a source names it and, when it is
     * the input of an operation, where the companion does. The companions of the machine and of its set are written
     * in time for whatever names them, so that nothing else is refused: an import, a field, a signature or, for a
     * javac told to read the methods after an error, a method.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"1 | fx.Doc | class Doc { | class Doc extends Notice {",
        "1 | fx.Doc | class Doc { | class Doc implements Notice {",
        "1 | fx.Doc | public void status(DocStatus"
            + " | public void status(Notice notice) { } public void status(DocStatus",
        "1 | fx.DocActions | class DocActions { | class DocActions extends Notice {",
        "1 | fx.DocActions | @GraphAction | public void publish(Notice notice) { } @GraphAction",
        "1 | fx.DocActions | @GraphAction public ActionOutcome | @GraphAction public Notice",
        "2 | fx.Docs | publish(Doc doc) | publish(Doc doc, Notice notice)"})
    void aTypeNobodyGeneratesIsAllThatJavacRefuses(int errors, TypeName declaration, Written declared,
            Replacement naming) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.compute(declaration, (TypeName name, String source) -> declared.replacedIn(source, naming));
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(USES, """
                package app;
                import fx.DocsRuntime;
                import fx.LibraryRuntime;
                final class Uses {
                    private DocsRuntime docs;
                    LibraryRuntime library(DocsRuntime runtime) {
                        docs = runtime;
                        Object type = fx.LibraryRuntime.class;
                        return null;
                    }
                }
                """);

        Compilation.Result result = Compilation.compileWithoutLifecycle(Compilation.prepare(sources),
                List.of("--should-stop=ifError=FLOW"));

        assertEquals(errors, result.errors().size(), result.describe());
        for (String error : result.errors()) {
            assertTrue(error.replaceAll("\\s+", " ").startsWith("cannot find symbol symbol: class Notice"),
                    result.describe());
        }
    }

    /** javac runs the round of the sources, the one of the companion and the last one, as it does without waiting. */
    @Test
    void aMachineThatWaitsForNoTypeAsksForNoRound() {
        assertCompiles(compile(TypedFixtures.minimal(), Map.of()));

        assertEquals(3, AnotherProcessor.rounds());
    }

    /** A file stands where the folder of the one that asks for a round goes: the last round writes the companions. */
    @Test
    void aRoundThatCannotBeAskedForLeavesTheCompanionsToTheLastOne() throws IOException {
        Map<TypeName, String> sources = waitingForANotice();
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        Compilation.Prepared prepared = Compilation.prepare(sources);
        Path folder = prepared.request().processorSourcesOutput()
                .resolve(GenerationFiles.CARRIER_PACKAGE.value().replace('.', '/'));
        Files.createDirectories(folder.getParent());
        Files.createFile(folder);

        Compilation.Result result = compile(prepared, Map.of());

        assertEquals(2, AnotherProcessor.rounds());
        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME) && result.hasGenerated(FxTypes.LIBRARY_RUNTIME),
                result.describe());
    }

    /** Nothing is left of what makes javac start another round, neither the file nor its folders. */
    @Test
    void waitingLeavesNothingBehind() throws IOException {
        Map<TypeName, String> sources = waitingForANotice();

        Compilation.Result result = compile(sources, Map.of(FxTypes.NOTICE, NOTICE_CLASS));

        assertCompiles(result);
        try (Stream<Path> files = Files.walk(result.output())) {
            assertEquals(Set.of("", "fx", "fx/DocsRuntime.java", "fx/Notice.java"), files
                    .map((Path file) -> result.output().relativize(file).toString().replace('\\', '/'))
                    .collect(Collectors.toSet()));
        }
    }

    /**
     * The type comes only once its processor sees the companion, which was written without it: the machine is then
     * checked as if the type had been there from the start, and the build completes, again and again.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"fx.Doc | class Doc { | class Doc extends Notice {",
        "fx.DocActions | class DocActions { | class DocActions extends Notice {"})
    void aTypeMayWaitForTheCompanion(TypeName declaration, Written declared, Replacement naming) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.compute(declaration, (TypeName name, String source) -> declared.replacedIn(source, naming));
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        Path project = Compilation.temporaryDirectory();
        for (int build = 0; build < 2; build++) {
            AnotherProcessor.generates(Map.of());
            AnotherProcessor.generatesAfter(FxTypes.DOCS_RUNTIME, FxTypes.NOTICE, NOTICE_CLASS);

            Compilation.Prepared prepared = Compilation.prepare(project, sources);
            assertCompiles(Compilation.compilePrepared(prepared, BOTH_PROCESSORS));

            assertTrue(Files.exists(GenerationFiles.PUBLISHED_INDEX.under(prepared.request().classesOutput())));
        }
    }

    /** The base that comes after the companion has an overload the companion would call instead of the condition. */
    @Test
    void sg599ACompanionThatALaterTypeWouldChange() {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.DOC_ACTIONS, OVERLOADED);
        Compilation.Prepared prepared = Compilation.prepare(sources);
        AnotherProcessor.generates(Map.of());
        AnotherProcessor.generatesAfter(FxTypes.DOCS_RUNTIME, FxTypes.OVERLOADS, Fixtures.OVERLOADS);

        Compilation.Result result = compile(prepared);

        assertEquals(List.of("[" + DiagnosticCode.SG599 + "] could not write fx.DocsRuntime again: a type it depends on"
                + " came after it was written"), result.errors(), result.describe());
    }

    /** The minimal machine with {@code source} as the source of its host. */
    private static Map<TypeName, String> host(String source) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOC_ACTIONS, source);
        return sources;
    }

    /** The minimal machine, whose host extends the type {@code Notice} that no source declares. */
    private static Map<TypeName, String> waitingForANotice() {
        return host(hostDeclaredWith("extends Notice"));
    }

    /** The source of the host of the minimal machine, whose class is declared with {@code clause}. */
    private static String hostDeclaredWith(String clause) {
        return Fixtures.hostDeclaredWith(clause, TypedFixtures.minimal().get(FxTypes.DOC_ACTIONS));
    }

    private static Compilation.Result compile(Map<TypeName, String> sources, Map<TypeName, String> generated) {
        return compile(Compilation.prepare(sources), generated);
    }

    private static Compilation.Result compile(Compilation.Prepared prepared, Map<TypeName, String> generated) {
        AnotherProcessor.generates(generated);
        return compile(prepared);
    }

    private static Compilation.Result compile(Compilation.Prepared prepared) {
        return Compilation.compileWithoutLifecycle(prepared, BOTH_PROCESSORS);
    }

    private static void assertCompiles(Compilation.Result result) {
        assertEquals(List.of(), result.errors(), result.describe());
        assertTrue(result.success(), result.describe());
    }
}
