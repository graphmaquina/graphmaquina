package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.Test;

/**
 * What the header of a machine must hold: a top-level interface ({@code SG502}) over an entity and two distinct
 * enums ({@code SG601}), properties that can serve the use they are named for ({@code SG503}), and, for every state
 * that is not terminal, one policy ({@code SG701}, {@code SG102}). A state that is not a constant of the machine's own
 * enum is javac's to refuse, and so is a reason.
 */
class MachineHeaderErrorsTest {

    /** The abstract class {@code Docs} that a header may be written over in the place of the facade. */
    private static final String DOCS_CLASS = "public abstract class Docs implements " + FacadeTexts.DOCS_MACHINE
            + " {\n}\n";

    /** A text of the facade. */
    private record Written(String text) {

        /** The typo that spells this text as {@code mistypedText}. */
        private Typo as(String mistypedText) {
            return new Typo(text, mistypedText);
        }
    }

    /** A text of the facade and the same text with a name mistyped, which {@link Written#as} makes. */
    private record Typo(String written, String mistyped) {

        /** {@code source} with the typo. */
        private String in(String source) {
            return source.replace(written, mistyped);
        }
    }

    /** A typo that spells {@code name}, which is no constant of the enum the machine takes it from. */
    private record MistypedConstant(Typo typo, SpelledName name) {

        private MistypedConstant(Typo typo, StateName state) {
            this(typo, new SpelledName(state.value()));
        }

        private MistypedConstant(Typo typo, TransitionName transition) {
            this(typo, new SpelledName(transition.value()));
        }
    }

    @Test
    void validDocsHasNoErrors() {
        Compilation.Result result = Compilation.compileTyped(Fixtures.validDocs());
        assertTrue(result.success(), result.describe());
    }

    /**
     * A state is an enum constant of the machine's own enum, and so is a reason, so a name that is not one is not a
     * diagnostic of this tool at all: javac refuses it at the value, wherever the header spells a state, an identifier
     * or a reason, and no companion is generated. javac 21 words that error as {@code cannot find symbol} and javac 25
     * as {@code an enum annotation value must be an enum constant}, and javac 21 reports a qualified name twice, so the
     * test reads where an error is, not what it says.
     */
    @Test
    void aStateThatIsNotAConstantIsRefusedByJavacAlone() {
        List<MistypedConstant> mistyped = List.of(
                new MistypedConstant(new Written(FacadeTexts.STARTS_AT_DRAFT).as("initial = DRAFTT"),
                        new StateName("DRAFTT")),
                new MistypedConstant(new Written(FacadeTexts.ENDS_ARCHIVED).as("terminals = {ARCHIVED, GONE}"),
                        new StateName("GONE")),
                new MistypedConstant(new Written(FacadeTexts.REVIEW_CYCLE).as("allowsCycle = LOOP"),
                        new StateName("LOOP")),
                new MistypedConstant(new Written("@DocsGraph.StatePolicy(state = DRAFT").as(
                        "@DocsGraph.StatePolicy(state = DRAF"), new StateName("DRAF")),
                new MistypedConstant(new Written("@DocsGraph.Transition(id = RETURN").as(
                        "@DocsGraph.Transition(id = RETURNN"), new TransitionName("RETURNN")),
                new MistypedConstant(new Written("otherwise = Refusal.DRAFT_SENT_TO_REVIEW").as(
                        "otherwise = Refusal.DRAFT_SENT_TO_REVEW"), new SpelledName("Refusal.DRAFT_SENT_TO_REVEW")));
        for (MistypedConstant constant : mistyped) {
            Typo typo = constant.typo();
            assertTrue(Fixtures.DOCS_HEADER.source().contains(typo.written()), typo.written());
            Map<TypeName, String> sources = Fixtures.withDocs(
                    Fixtures.DOCS_HEADER.replace(typo.written(), typo.mistyped()), Fixtures.DOCS_BODY);
            long start = sources.get(FxTypes.DOCS).indexOf(typo.mistyped())
                    + typo.mistyped().lastIndexOf(constant.name().value());

            Compilation.Result result = Compilation.compileTyped(sources);

            assertFalse(result.success(), result.describe());
            assertEquals(List.of(), result.codedErrors(), result.describe());
            assertTrue(result.diagnostics().stream().anyMatch((Diagnostic<? extends JavaFileObject> diagnostic) ->
                    diagnostic.getKind() == Diagnostic.Kind.ERROR && diagnostic.getStartPosition() == start
                            && diagnostic.getEndPosition() == start + constant.name().value().length()),
                    result.describe());
            assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        }
    }

    /**
     * A generated symbol or a class named in a declaration is javac's to refuse when its name is mistyped, as a
     * constant is, with every source of the compilation handed to javac. The processor reads such a value as one
     * javac already refused: it does not report the machine as one the compilation never processed ({@code SG602}),
     * nor an edge whose action it cannot read as an edge without one ({@code SG507}), nor anything else.
     */
    @Test
    void aMistypedSymbolIsRefusedByJavacAlone() {
        List<Typo> typos = List.of(
                new Written(FacadeTexts.STATE_PROPERTY).as("state = DocRefs.Statuss.class"),
                new Written(FacadeTexts.ID_PROPERTY).as(FacadeTexts.UNKNOWN_ID_PROPERTY),
                new Written(FacadeTexts.PUBLISH_ACTION).as("action = DocActionsRefs.Publsh.class"),
                new Written(FacadeTexts.APPROVED_GUARD).as("guards = DocActionsRefs.Aproved.class"),
                new Written("afterCommit = DocActionsRefs.Notify.class").as(
                        "afterCommit = DocActionsRefs.Notfy.class"),
                new Written("action = DocActionsRefs.ArchiveAsync.class").as(
                        "action = DocActionsRefs.ArchivAsync.class"),
                new Written("kind = Unavailable.class").as("kind = Unavailabl.class"),
                new Written("failsOn = Broken.class").as("failsOn = Brokn.class"),
                new Written(FacadeTexts.WATCHED_PEERS).as("peers = DocRefs.Pags.class"),
                new Written(FacadeTexts.WATCHED_OWNER).as("owner = PageRefs.Dc.class"));
        Map<TypeName, String> valid = Fixtures.withLibrary(Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH),
                Fixtures.DOCS_BODY.replace(FacadeTexts.RETURN_ROUTE, Fixtures.FAILURE_ROUTES), Fixtures.LIBRARY);
        valid.put(FxTypes.UNAVAILABLE, Fixtures.UNAVAILABLE);
        valid.put(FxTypes.BROKEN, Fixtures.BROKEN);
        Compilation.Result accepted = Compilation.compileTyped(valid);
        assertTrue(accepted.success(), accepted.describe());
        List<String> offenders = new ArrayList<>();
        for (Typo typo : typos) {
            Map<TypeName, String> sources = new LinkedHashMap<>(valid);
            assertTrue(sources.get(FxTypes.DOCS).contains(typo.written()), typo.written());
            sources.put(FxTypes.DOCS, typo.in(sources.get(FxTypes.DOCS)));

            Compilation.Result result = Compilation.compileTyped(sources);

            if (result.success() || !result.codedErrors().isEmpty()
                    || result.errors().stream().noneMatch(error -> error.contains(Compilation.CANNOT_FIND_SYMBOL))) {
                offenders.add(typo.mistyped() + "\n" + result.describe());
            }
        }
        assertTrue(offenders.isEmpty(), String.join("\n", offenders));
    }

    @Test
    void sg502NotAnInterface() {
        Map<TypeName, String> notInterface = Fixtures.domain();
        notInterface.put(FxTypes.DOCS, Fixtures.DOCS_IMPORTS + Fixtures.DOCS_HEADER + DOCS_CLASS);
        Compilation.Result result = Compilation.compileTyped(notInterface);
        assertTrue(result.hasError(DiagnosticCode.SG502), result.describe());
    }

    /**
     * A nested machine that declares its whole graph with the vocabulary the generator emits for it,
     * {@code HolderDocsGraph}, is refused for being nested, and for nothing else, and no companion is generated.
     */
    @Test
    void sg502NestedInterfaceIsRejectedAndGeneratesNothing() throws IOException {
        Map<TypeName, String> nested = Fixtures.domain();
        nested.put(FxTypes.HOLDER, Fixtures.DOCS_IMPORTS.replace(FacadeTexts.GENERATED_MACHINE, "")
                + "public final class Holder {\n" + FacadeTexts.GENERATED_MACHINE
                + (Fixtures.DOCS_HEADER + FacadeTexts.OPENING + Fixtures.DOCS_BODY)
                        .replace("@DocsGraph.", "@HolderDocsGraph.") + "}\n}\n");
        Compilation.Result result = Compilation.compileTyped(nested);
        assertEquals(List.of("[" + DiagnosticCode.SG502
                + "] Docs must be a top-level interface: the generated companion lives next to it in"
                + " the package"), result.errors(), result.describe());
        try (Stream<Path> generated = Files.walk(result.output())) {
            assertEquals(List.of(), generated.filter(Files::isRegularFile).toList(), result.describe());
        }
    }

    /**
     * A nested machine is told that it must be top-level, whether or not it applies the Definition generated for
     * it. It is never told to apply that Definition first, which would only lead to the same refusal.
     */
    @Test
    void sg502NestedInterfaceIsToldToBeTopLevelWhetherOrNotItAppliesItsDefinition() {
        String definition = "@HolderInnerGraph.Definition(" + String.join(", ", FacadeTexts.STARTS_AT_DRAFT,
                FacadeTexts.ENDS_ARCHIVED, FacadeTexts.STATE_PROPERTY, FacadeTexts.ID_PROPERTY) + ")\n";
        for (String header : List.of("", definition)) {
            Map<TypeName, String> sources = Fixtures.domain();
            sources.put(FxTypes.HOLDER, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    import static fx.DocStatus.*;
                    public final class Holder {
                        @GenerateGraphApi(reasons = Refusal.class)
                        %s
                        public interface Inner extends Machine<Doc, DocStatus, DocTransition> { }
                    }
                    """.formatted(header));

            Compilation.Result result = Compilation.compileTyped(sources);

            assertFalse(result.success(), result.describe());
            assertEquals(List.of("[" + DiagnosticCode.SG502
                    + "] Inner must be a top-level interface: the generated companion lives next to"
                    + " it in the package"), result.errors(), result.describe());
        }
    }

    /**
     * A machine declared as a class is told that it must be an interface, whether or not it applies the Definition
     * generated for it. It is never told to apply that Definition first, which would only lead to the same refusal.
     */
    @Test
    void sg502NotAnInterfaceIsToldSoWhetherOrNotItAppliesItsDefinition() {
        for (FacadeHeader header : List.of(new FacadeHeader(""), Fixtures.DOCS_HEADER)) {
            Map<TypeName, String> sources = Fixtures.domain();
            sources.put(FxTypes.DOCS, Fixtures.DOCS_IMPORTS + header + DOCS_CLASS);

            Compilation.Result result = Compilation.compileTyped(sources);

            assertFalse(result.success(), result.describe());
            assertEquals(List.of("[" + DiagnosticCode.SG502 + "] Docs must be an interface extending Machine<E, S, T>"),
                    result.errors(),
                    result.describe());
        }
    }

    /**
     * The machine still declares the vocabulary generated for it, but its own {@code Machine<E, S, T>} no
     * longer resolves to two distinct enums. The declaration itself is valid Java, so it is not SG502: the
     * generics are what contradict, and the catalogue gives that to SG601.
     */
    @Test
    void sg601StatesAndTransitionsThatAreNotTwoDistinctEnums() {
        Compilation.Prepared prepared = Compilation.prepare(Fixtures.validDocs());
        ManifestEdits.original(prepared, FxTypes.DOCS, (String docs) -> docs
                .replace(FacadeTexts.DOCS_MACHINE.value(), "Machine<Doc, DocStatus, DocStatus>"));

        Compilation.Result result = Compilation.compilePrepared(prepared);

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG601), result.describe());
        assertEquals(0, result.countError(DiagnosticCode.SG502), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    /** A property symbol exists, but the accessors it names cannot read or write what the use requires. */
    @Test
    void sg503APropertyThatCannotServeTheUseItIsNamedFor() {
        Compilation.Result state = Compilation.compileTyped(Fixtures.withDocs(
                Fixtures.DOCS_HEADER.replace(FacadeTexts.STATE_PROPERTY, "state = DocRefs.Pages.class"),
                Fixtures.DOCS_BODY));
        assertTrue(state.hasError(DiagnosticCode.SG503), state.describe());
        assertTrue(state.hasError(DiagnosticCode.SG503, "'pages'"), state::describe);
    }

    @Test
    void sg701MissingPolicyAndSg102DuplicatePolicy() {
        Compilation.Result missing = Compilation.compileTyped(Fixtures.withDocs(
                Fixtures.DOCS_HEADER.replace(
                        "@DocsGraph.StatePolicy(state = PUBLISHED, otherwise = "
                                + "Refusal.PUBLISHED_ONLY_ARCHIVED)\n", ""),
                Fixtures.DOCS_BODY));
        assertTrue(missing.hasError(DiagnosticCode.SG701), missing.describe());
        assertTrue(missing.errors().get(0).contains("PUBLISHED"), missing.describe());

        Compilation.Result duplicate = Compilation.compileTyped(Fixtures.withDocs(
                Fixtures.DOCS_HEADER.with("@DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.AGAIN)\n"),
                Fixtures.DOCS_BODY));
        assertTrue(duplicate.hasError(DiagnosticCode.SG102), duplicate.describe());
        assertEquals(0, duplicate.countError(DiagnosticCode.SG701), duplicate.describe());
    }

    @Test
    void terminalMayCarryAPolicyWithACustomReason() {
        Compilation.Result result = Compilation.compileTyped(Fixtures.withDocs(
                Fixtures.DOCS_HEADER.with(
                        "@DocsGraph.StatePolicy(state = ARCHIVED, otherwise = Refusal.ARCHIVED_FROZEN)\n"),
                Fixtures.DOCS_BODY));
        assertTrue(result.success(), result.describe());
    }
}
