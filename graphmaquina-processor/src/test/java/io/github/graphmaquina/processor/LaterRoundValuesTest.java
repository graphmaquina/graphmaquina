package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A class literal javac cannot resolve in the first round, or a constant that gives a text or a number, may name a
 * type a later round brings: the machine's own companion, or a type another processor generates. Such a value is
 * legal, and javac refuses it only if no round resolves it.
 *
 * <p>The value of an annotation StateGraph does not own, the application's or another tool's, never affects the
 * machine, which gets its companion and its place in the published index whatever such a value names. A value of
 * StateGraph's own vocabulary is read once a round resolves it: the machine, and a set that holds it, wait for that
 * round, where the set builds every machine it holds as a set of the first round would, even one the first round
 * resolved; so does a set another processor generates. A value no round resolves is javac's alone to refuse, which
 * {@code MachineHeaderErrorsTest} pins, and the machine is still checked declaration by declaration. A text that reads
 * like javac's placeholder for such a value is still a text. javac itself refuses, before any processor runs, such a
 * constant in an annotation repeated without its container, and a state or an identifier that is not an enum
 * constant.</p>
 */
class LaterRoundValuesTest {

    private static final TypeName TEXTS_NAME = new TypeName("fx.Texts");
    private static final TypeName BROKEN_NAME = new TypeName("fx.model.Broken");
    private static final TypeName LIBRARY_RUNTIME = new TypeName("fx.app.LibraryRuntime");
    private static final TypeName STAGE = new TypeName("fx.model.Stage");
    private static final TypeName LIBRARY = new TypeName("fx.app.Library");

    private static final String PUBLISHED = "META-INF/graphmaquina/exports.json";

    /** An application annotation that takes a class, which {@link ManifestProcessors.Other} claims. */
    private static final String MARKER = """
            package fx;
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Target;
            @Target({ElementType.TYPE, ElementType.METHOD})
            public @interface OtherMarker { Class<?> value(); }
            """;

    private static final String PUBLISH = "    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);";

    /** The policies of {@link Fixtures#DOCS_HEADER}, repeated without their container. */
    private static final String POLICIES = """
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = "a draft is sent to review")
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = "a review is published or sent back")
            @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = "a published doc can only be archived")
            """;

    /** The same policies in their container, the text of DRAFT's policy a constant of {@code Texts}. */
    private static final String CONTAINED_POLICIES = """
            @DocsGraph.StatePolicies({
                    @DocsGraph.StatePolicy(state = DRAFT, otherwise = Texts.DRAFT),
                    @DocsGraph.StatePolicy(state = REVIEW, otherwise = "a review is published or sent back"),
                    @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = "a published doc can only be archived")})
            """;

    /** The texts {@link AnotherProcessor} generates for a header that names them. */
    private static final String TEXTS = """
            package fx;
            public final class Texts {
                public static final String DRAFT = "a draft goes " + "to review first";
                public static final String NEVER_ARCHIVED = "a draft is never archived";
                private Texts() { }
            }
            """;

    /** The exception Docs fails on in {@link #staged}, which {@link AnotherProcessor} generates. */
    private static final String BROKEN = """
            package fx.model;
            public final class Broken extends RuntimeException {
                private static final long serialVersionUID = 1L;
            }
            """;

    /** A rejection whose reason is a constant of {@code Texts}. */
    private static final String NEVER_ARCHIVED =
            "@DocsGraph.Reject(from = DRAFT, transition = ARCHIVE, reason = Texts.NEVER_ARCHIVED)\n";

    @Test
    void anApplicationAnnotationOnTheFacadeMayNameTheCompanion() {
        Map<TypeName, String> sources = marked(TypedFixtures.minimal());
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("@GenerateGraphApi\n",
                "@GenerateGraphApi\n@OtherMarker(DocsRuntime.class)\n"));

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = compile(prepared, ManifestProcessors.Other.class);

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertTrue(Files.isRegularFile(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    @Test
    void anApplicationAnnotationOnAnOperationMayNameTheCompanion() {
        Map<TypeName, String> sources = marked(TypedFixtures.minimal());
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(PUBLISH,
                "    @OtherMarker(DocsRuntime.class)\n" + PUBLISH));

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = compile(prepared, ManifestProcessors.Other.class);

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertTrue(Files.isRegularFile(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    /** {@link AnotherProcessor} generates {@code fx.Extra} in the first round, which javac resolves in the second. */
    @Test
    void anApplicationAnnotationMayNameATypeAnotherProcessorGenerates() {
        Map<TypeName, String> sources = marked(TypedFixtures.minimal());
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("@GenerateGraphApi\n",
                "@GenerateGraphApi\n@OtherMarker(Extra.class)\n"));
        AnotherProcessor.generates(Map.of(new TypeName("fx.Extra"), "package fx;\npublic final class Extra { }\n"));

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = compile(prepared, ManifestProcessors.Other.class, AnotherProcessor.class);

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertTrue(Files.isRegularFile(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    /**
     * A class literal of an application annotation that names no type at all is javac's to refuse, and nothing
     * else: the machine is built and generated as if the annotation were not there.
     */
    @Test
    void anApplicationAnnotationNamingNoTypeLeavesTheMachineToItself() {
        Map<TypeName, String> sources = marked(TypedFixtures.minimal());
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("@GenerateGraphApi\n",
                "@GenerateGraphApi\n@OtherMarker(Nowhere.class)\n"));

        Compilation.Result result = compile(Compilation.prepare(sources), ManifestProcessors.Other.class);

        assertFalse(result.success(), result.describe());
        assertFalse(result.errors().isEmpty(), result.describe());
        assertTrue(result.errors().stream().allMatch((String error) -> error.contains("cannot find symbol")
                && !error.contains("[SG")), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    /**
     * The exception a transition fails on and the failure kind a recovery names are classes {@link AnotherProcessor}
     * generates in the first round. Docs waits for the second round, which resolves both; so does the set that holds
     * it, while Pages is generated in the first. No companion is written in the last round, which
     * {@code -Xlint:processing} would warn of and {@code -Werror} refuse.
     */
    @Test
    void aMachineWaitsForTheRoundThatBringsATypeItsDeclarationsName() {
        Map<TypeName, String> sources = Fixtures.withLibrary(Fixtures.DOCS_HEADER + Fixtures.DOCS_WATCH,
                Fixtures.DOCS_BODY.replace("onFailure = RETURN,", """
                    failsOn = Broken.class,
                    recoveries = @DocsGraph.Recovery(kind = Unavailable.class, transition = RETURN),
                    onFailure = RETURN,"""), Fixtures.LIBRARY);
        AnotherProcessor.generates(Map.of(
                FxTypes.UNAVAILABLE, """
                        package fx;
                        import io.github.graphmaquina.api.FailureKind;
                        public record Unavailable() implements FailureKind { }
                        """,
                FxTypes.BROKEN, """
                        package fx;
                        public final class Broken extends RuntimeException {
                            private static final long serialVersionUID = 1L;
                        }
                        """));

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = compile(prepared, AnotherProcessor.class);

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(), result.diagnostics(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertTrue(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertTrue(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
        assertTrue(Files.isRegularFile(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    /**
     * A symbol no round resolves leaves the machine to javac's {@code cannot find symbol}, decided once processing
     * is over, but every other problem of its declarations is still reported then, here a state given two
     * policies; the set that holds it waits with it and gets no companion either.
     */
    @Test
    void aMachineNoRoundResolvesIsStillCheckedDeclarationByDeclaration() {
        String header = Fixtures.DOCS_HEADER.replace("id = DocRefs.Id.class", "id = DocRefs.Ids.class")
                + "@DocsGraph.StatePolicy(state = DRAFT, otherwise = \"a draft again\")\n";
        Map<TypeName, String> sources = Fixtures.withLibrary(header + Fixtures.DOCS_WATCH, Fixtures.DOCS_BODY,
                Fixtures.LIBRARY);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG102), result.describe());
        assertEquals(1, result.errors().stream().filter((String error) -> error.contains("[SG")).count(),
                result.describe());
        assertTrue(result.errors().stream().anyMatch((String error) -> error.contains("cannot find symbol")),
                result.describe());
        assertTrue(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
    }

    /**
     * The text of a policy, in the container of the policies, and the reason of a rejection are constants of a class
     * {@link AnotherProcessor} generates in the first round. Docs waits for the second round, which resolves both,
     * and its companion carries their text; so does the set that holds it, while Pages is generated in the first.
     */
    @Test
    void aMachineWaitsForTheRoundThatBringsTheConstantOfAText() {
        String header = Fixtures.DOCS_HEADER.replace(POLICIES, CONTAINED_POLICIES) + NEVER_ARCHIVED;
        Map<TypeName, String> sources = Fixtures.withLibrary(header + Fixtures.DOCS_WATCH, Fixtures.DOCS_BODY,
                Fixtures.LIBRARY);
        AnotherProcessor.generates(Map.of(TEXTS_NAME, TEXTS));

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = compile(prepared, AnotherProcessor.class);

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(), result.diagnostics(), result.describe());
        String companion = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(companion.contains("\"a draft goes to review first\""), companion);
        assertTrue(companion.contains("\"a draft is never archived\""), companion);
        assertFalse(companion.contains("<error>"), companion);
        assertTrue(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertTrue(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
        assertTrue(Files.isRegularFile(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    /**
     * javac itself refuses a constant it cannot resolve yet in an annotation repeated without its container, in
     * the first round and before any processor runs, even when a later round would bring it.
     */
    @Test
    void javacRefusesAnUnresolvedConstantInAnAnnotationRepeatedWithoutItsContainer() {
        String header = Fixtures.DOCS_HEADER.replace("\"a draft is sent to review\"", "Texts.DRAFT");
        Map<TypeName, String> sources = Fixtures.withLibrary(header + Fixtures.DOCS_WATCH, Fixtures.DOCS_BODY,
                Fixtures.LIBRARY);
        AnotherProcessor.generates(Map.of(TEXTS_NAME, TEXTS));

        Compilation.Result result = compile(Compilation.prepare(sources), AnotherProcessor.class);

        assertFalse(result.success(), result.describe());
        assertTrue(result.errors().stream().anyMatch((String error) -> error.contains("expression not allowed")),
                result.describe());
        assertTrue(result.errors().stream().noneMatch((String error) -> error.contains("[SG")), result.describe());
        assertFalse(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    /**
     * A state or an identifier is an enum constant of the machine's own enum, never a constant a later round
     * brings: javac refuses any other value before any processor runs.
     */
    @Test
    void javacRefusesAStateThatIsNotAnEnumConstant() {
        Map<TypeName, String> sources = Fixtures.withLibrary(Fixtures.DOCS_HEADER
                + "@DocsGraph.Reject(from = States.FIRST, transition = ARCHIVE, reason = \"never\")\n"
                + Fixtures.DOCS_WATCH, Fixtures.DOCS_BODY, Fixtures.LIBRARY);
        AnotherProcessor.generates(Map.of(new TypeName("fx.States"), """
                package fx;
                public final class States {
                    public static final DocStatus FIRST = DocStatus.DRAFT;
                    private States() { }
                }
                """));

        Compilation.Result result = compile(Compilation.prepare(sources), AnotherProcessor.class);

        assertFalse(result.success(), result.describe());
        assertTrue(result.errors().stream().anyMatch((String error) -> error.contains("must be an enum constant")),
                result.describe());
        assertTrue(result.errors().stream().noneMatch((String error) -> error.contains("[SG")), result.describe());
        assertFalse(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    /** The seconds and the nanos of a timeout are constants of a class another processor generates. */
    @Test
    void aMachineWaitsForTheRoundThatBringsTheConstantOfATimeout() {
        Map<TypeName, String> sources = Fixtures.withLibrary(Fixtures.DOCS_HEADER + Fixtures.DOCS_WATCH,
                Fixtures.DOCS_BODY.replace("@Timeout(seconds = 2)",
                        "@Timeout(seconds = Limits.SECONDS, nanos = Limits.NANOS)"), Fixtures.LIBRARY);
        AnotherProcessor.generates(Map.of(new TypeName("fx.Limits"), """
                package fx;
                public final class Limits {
                    public static final long SECONDS = 3;
                    public static final int NANOS = 500_000_000;
                    private Limits() { }
                }
                """));

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = compile(prepared, AnotherProcessor.class);

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(), result.diagnostics(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME).contains("\"PT3.5S\""),
                result.generated(FxTypes.DOCS_RUNTIME));
        assertTrue(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
        assertTrue(Files.isRegularFile(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    /**
     * A text that reads like javac's placeholder for a value it could not resolve is still a text: the machine is
     * generated with that very text.
     */
    @Test
    void aTextThatReadsLikeAnUnresolvedValueIsStillAText() {
        String header = Fixtures.DOCS_HEADER.replace("\"a draft is sent to review\"", "\"<error>\"");
        Map<TypeName, String> sources = Fixtures.withLibrary(header + Fixtures.DOCS_WATCH, Fixtures.DOCS_BODY,
                Fixtures.LIBRARY);

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = compile(prepared);

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(), result.diagnostics(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME).contains("\"<error>\""),
                result.generated(FxTypes.DOCS_RUNTIME));
        assertTrue(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
        assertTrue(Files.isRegularFile(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    /**
     * A constant no round resolves is javac's to refuse, as {@code cannot find symbol} once processing is over: the
     * machine, and the set that holds it, get no companion, rather than one that carries javac's placeholder for the
     * text.
     */
    @Test
    void aTextNoRoundResolvesLeavesTheMachineWithoutACompanion() {
        Map<TypeName, String> sources = Fixtures.withLibrary(
                Fixtures.DOCS_HEADER + NEVER_ARCHIVED + Fixtures.DOCS_WATCH,
                Fixtures.DOCS_BODY, Fixtures.LIBRARY);

        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result result = Compilation.compilePrepared(prepared);

        assertFalse(result.success(), result.describe());
        assertFalse(result.errors().isEmpty(), result.describe());
        assertTrue(result.errors().stream().allMatch((String error) -> error.contains("cannot find symbol")
                && !error.contains("[SG")), result.describe());
        assertTrue(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
        assertFalse(Files.exists(prepared.request().classesOutput().resolve(PUBLISHED)), result.describe());
    }

    /**
     * Docs fails on a class {@link AnotherProcessor} generates in the first round, so it waits for the second, and
     * so does the set that holds it, which then builds Pages from the model the first round resolved. The writer of
     * Pages takes a package-private type of Pages' package, which the set's package cannot name: the set calls that
     * writer as a set of the first round would, without a cast to that type.
     */
    @Test
    void aSetOfALaterRoundCallsTheWriterOfAMachineOfAnEarlierOneAsTheFirstRoundWould() {
        AnotherProcessor.generates(Map.of(BROKEN_NAME, BROKEN));

        Compilation.Result result = compile(Compilation.prepare(staged("Broken")), AnotherProcessor.class);

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(), result.diagnostics(), result.describe());
        assertTrue(result.generated(LIBRARY_RUNTIME).contains(".status(state)"),
                result.generated(LIBRARY_RUNTIME));
    }

    /**
     * The companion of a set is the same whichever round builds it: the set of a compilation where Docs waits for
     * the class it fails on is the set of one where nothing waits.
     */
    @Test
    void aSetIsGeneratedTheSameInALaterRound() {
        Map<TypeName, String> waiting = staged("Broken");
        waiting.put(STAGE, "package fx.model;\npublic interface Stage { }\n");
        Map<TypeName, String> immediate = staged("IllegalStateException");
        immediate.put(STAGE, "package fx.model;\npublic interface Stage { }\n");
        AnotherProcessor.generates(Map.of(BROKEN_NAME, BROKEN));
        Compilation.Result later = compile(Compilation.prepare(waiting), AnotherProcessor.class);
        AnotherProcessor.generates(Map.of());
        Compilation.Result first = compile(Compilation.prepare(immediate), AnotherProcessor.class);

        assertTrue(later.success(), later.describe());
        assertTrue(first.success(), first.describe());
        assertEquals(first.generated(LIBRARY_RUNTIME), later.generated(LIBRARY_RUNTIME));
    }

    /** A set {@link AnotherProcessor} generates in the first round holds machines the first round resolved. */
    @Test
    void aSetAnotherProcessorGeneratesCallsTheWriterAsTheFirstRoundWould() {
        Map<TypeName, String> sources = staged("IllegalStateException");
        AnotherProcessor.generates(Map.of(LIBRARY, sources.remove(LIBRARY)));

        Compilation.Result result = compile(Compilation.prepare(sources), AnotherProcessor.class);

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(), result.diagnostics(), result.describe());
        assertTrue(result.generated(LIBRARY_RUNTIME).contains(".status(state)"),
                result.generated(LIBRARY_RUNTIME));
    }

    /**
     * Pages and Docs in {@code fx.model}, and the set that holds both in {@code fx.app}. The entity of Pages has a
     * state writer that takes {@code Stage}, a package-private interface its state enum implements; Docs's edge
     * fails on {@code failsOn}.
     */
    private static Map<TypeName, String> staged(String failsOn) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putPagesModel(sources);
        putDocsModel(sources, failsOn);
        sources.put(LIBRARY, """
                package fx.app;
                import fx.model.Docs;
                import fx.model.Pages;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                @StateGraphs
                public interface Library extends Machines {
                    Docs docs();
                    Pages pages();
                }
                """);
        return sources;
    }

    /** The package-private {@code Stage}, and the machine of the pages whose state writer takes it. */
    private static void putPagesModel(Map<TypeName, String> sources) {
        sources.put(STAGE, "package fx.model;\ninterface Stage { }\n");
        sources.put(new TypeName("fx.model.PageStatus"),
                "package fx.model;\npublic enum PageStatus implements Stage { OPEN, DONE }\n");
        sources.put(new TypeName("fx.model.PageTransition"),
                "package fx.model;\npublic enum PageTransition { FINISH }\n");
        sources.put(new TypeName("fx.model.Page"), """
                package fx.model;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Page {
                    @GraphProperty private PageStatus status = PageStatus.OPEN;
                    @GraphProperty public String id() { return "page"; }
                    public PageStatus status() { return status; }
                    public void status(Stage value) { status = (PageStatus) value; }
                }
                """);
        sources.put(new TypeName("fx.model.Pages"), """
                package fx.model;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import static fx.model.PageStatus.*;
                import static fx.model.PageTransition.*;
                @GenerateGraphApi
                @PagesGraph.Definition(initial = OPEN, terminals = DONE, state = PageRefs.Status.class,
                        id = PageRefs.Id.class)
                @PagesGraph.StatePolicy(state = OPEN, otherwise = "a page is finished")
                @PagesGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                public interface Pages extends Machine<Page, PageStatus, PageTransition> { }
                """);
    }

    /** The machine of the docs, whose edge fails on {@code failsOn}, with its entity and its static action host. */
    private static void putDocsModel(Map<TypeName, String> sources, String failsOn) {
        sources.put(new TypeName("fx.model.DocStatus"),
                "package fx.model;\npublic enum DocStatus { DRAFT, PUBLISHED }\n");
        sources.put(new TypeName("fx.model.DocTransition"),
                "package fx.model;\npublic enum DocTransition { PUBLISH }\n");
        sources.put(new TypeName("fx.model.Doc"), """
                package fx.model;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Doc {
                    @GraphProperty private DocStatus status = DocStatus.DRAFT;
                    @GraphProperty public String id() { return "doc"; }
                    public DocStatus status() { return status; }
                    public void status(DocStatus value) { status = value; }
                }
                """);
        sources.put(new TypeName("fx.model.DocActions"), """
                package fx.model;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public final class DocActions {
                    private DocActions() { }
                    @GraphAction
                    public static ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        sources.put(new TypeName("fx.model.Docs"), """
                package fx.model;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import static fx.model.DocStatus.*;
                import static fx.model.DocTransition.*;
                @GenerateGraphApi
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED, state = DocRefs.Status.class,
                        id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = "a draft is published")
                @DocsGraph.Transition(id = PUBLISH, from = DRAFT, to = PUBLISHED, action = DocActionsRefs.Publish.class,
                        failsOn = %s.class)
                public interface Docs extends Machine<Doc, DocStatus, DocTransition> { }
                """.formatted(failsOn));
    }

    /** {@code sources} with {@link #MARKER}. */
    private static Map<TypeName, String> marked(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.OtherMarker"), MARKER);
        return sources;
    }

    /** Compiles {@code prepared} with the build's lifecycle, the processor and {@code others} after it. */
    private static Compilation.Result compile(Compilation.Prepared prepared, Class<?>... others) {
        List<String> processors = new ArrayList<>(List.of(StateGraphProcessor.class.getName()));
        for (Class<?> other : others) {
            processors.add(other.getName());
        }
        return Compilation.compilePrepared(prepared, List.of("-processor", String.join(",", processors)));
    }
}
