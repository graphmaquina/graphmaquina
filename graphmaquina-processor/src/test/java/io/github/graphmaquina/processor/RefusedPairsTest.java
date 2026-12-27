package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * What the processor answers to a watch or a sub-machine it refuses for its pair, for the types it is made with or
 * for the alternatives of a rule: the whole list of errors. A refused binding is told what refused it, and its other
 * values, which the refusal leaves unread, draw nothing more.
 */
class RefusedPairsTest {

    /** A sub-machine whose {@code child} holds two values, which is an error of its own where it is read. */
    private static final String TWO_CHILDREN = """
            @DocsPages.Submachine(state = REVIEW, child = {DocRefs.Current.class, DocRefs.Current.class},
                parent = PageRefs.Doc.class, exits = @DocsPages.Exit(on = PageStatus.DONE, transition = COMPLETE))
            """;

    /** A watch without rules, which is an error of its own where they are read. */
    private static final String NO_RULES = """
            @DocsPages.Watch(state = REVIEW, peers = DocRefs.Pages.class, owner = PageRefs.Doc.class, rules = {})
            """;

    @Test
    void sg509AWatchedPeerWithSeveralTypesTheCompanionCannotAccess() {
        assertErrors(Compilation.compileTyped(fromAnotherPackage(
                TypedFixtures.watching(TypedFixtures.PEERS, NO_RULES), FxTypes.PAGE, FxTypes.PAGE_TRANSITION)),
                "[" + DiagnosticCode.SG509 + "] fx.Pages is watched with fx.Page and fx.PageTransition, which package"
                        + " app, where the companion of Docs is generated, cannot access: make them public");
    }

    @Test
    void sg509AWatchedPeerWithOneTypeTheCompanionCannotAccess() {
        assertErrors(Compilation.compileTyped(fromAnotherPackage(
                TypedFixtures.watching(TypedFixtures.PEERS, NO_RULES), FxTypes.PAGE_TRANSITION)),
                "[" + DiagnosticCode.SG509 + "] fx.Pages is watched with fx.PageTransition, which package app, where"
                        + " the companion of Docs is generated, cannot access: make it public");
    }

    @Test
    void sg509AChildWithSeveralTypesTheCompanionCannotAccess() {
        assertErrors(Compilation.compileTyped(fromAnotherPackage(
                TypedSubmachineTest.bound(TWO_CHILDREN), FxTypes.PAGE, FxTypes.PAGE_TRANSITION)),
                "[" + DiagnosticCode.SG509 + "] fx.Pages is bound as a sub-machine with fx.Page and fx.PageTransition,"
                        + " which package app, where the companion of Docs is generated, cannot access: make them"
                        + " public");
    }

    /** {@code DocRefs.Pages} is no way to one page, but which ways the binding needs is told first. */
    @Test
    void sg806ABindingWithTooManyWaysIsNotToldOfTheirTypes() {
        assertErrors(Compilation.compileTyped(TypedSubmachineTest.bound("""
                @DocsPages.Submachine(state = REVIEW, child = DocRefs.Pages.class, parent = PageRefs.Doc.class,
                    parentLookup = DocLookupsRefs.DocOf.class,
                    exits = @DocsPages.Exit(on = PageStatus.DONE, transition = COMPLETE))
                """)), "[" + DiagnosticCode.SG806 + "] Docs.REVIEW: Pages governs Page, so the sub-machine needs child"
                + " and one of parent or parentLookup");
    }

    @Test
    void sg508ARuleNamesTheAlternativesItDeclares() {
        String rule = "] a rule declares exactly one of condition, allIn, anyIn or noneIn; this one declares ";

        assertErrors(Compilation.compileTyped(TypedFixtures.watching(TypedFixtures.PEERS, """
                @DocsPages.Watch(state = REVIEW, peers = DocRefs.Pages.class, owner = PageRefs.Doc.class,
                    rules = {
                        @DocsPages.When(transition = PUBLISH),
                        @DocsPages.When(allIn = PageStatus.DONE, noneIn = PageStatus.OPEN, transition = PUBLISH)
                    })
                """)), "[" + DiagnosticCode.SG508 + rule + "none",
                "[" + DiagnosticCode.SG508 + rule + "[allIn, noneIn]");
    }

    /** The peer stopped being a machine over two enums after the vocabulary of the pair was generated. */
    @Test
    void sg509APeerThatNoLongerResolvesItsTypes() throws IOException {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.watching());
        edit(prepared.request().sources().get(0), FxTypes.PAGES,
                "Machine<Page, PageStatus, PageTransition>", "Machine<Page, PageStatus, PageStatus>");

        assertErrors(Compilation.compilePrepared(prepared),
                "[" + DiagnosticCode.SG509 + "] fx.Pages must be an interface extending Machine<E, S, T> with a"
                        + " concrete entity type and two distinct enum types for its states and its transition"
                        + " identifiers",
                "[" + DiagnosticCode.SG601 + "] Pages does not resolve Machine<E, S, T> to a concrete entity"
                        + " type and two distinct enum types for its states and its transition identifiers");
    }

    /** The generated annotation type was edited, and no longer says which peer it is for. */
    @Test
    void sg606TheVocabularyOfAPairThatNamesNoPeer() throws IOException {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.watching());
        edit(prepared.request().sourcesOutput(), new TypeName("fx.DocsPages"), "peer = fx.Pages.class", "peer = {}");

        assertErrors(Compilation.compilePrepared(prepared),
                "[" + DiagnosticCode.SG606 + "] fx.DocsPages.Watch names no single peer machine, so it is not the"
                        + " vocabulary of a pair",
                "[" + DiagnosticCode.SG608 + "] fx.Pages is declared as a peer of Docs but no watch or sub-machine of"
                        + " it uses that pair; declare the peers this machine watches or binds, and only those");
    }

    /**
     * {@code sources} with the facade {@code Docs} moved to the package {@code app}, without the set that holds it,
     * and with the types {@code hidden} visible in the package {@code fx} only.
     */
    private static Map<TypeName, String> fromAnotherPackage(Map<TypeName, String> sources, TypeName... hidden) {
        sources.remove(FxTypes.LIBRARY);
        sources.put(new TypeName("app.Docs"), sources.remove(FxTypes.DOCS)
                .replace("package fx;", "package app;\nimport fx.*;"));
        for (TypeName type : hidden) {
            sources.put(type, sources.get(type).replaceFirst("public (?=final class|enum)", ""));
        }
        return sources;
    }

    /** Replaces {@code from} with {@code to} in the source of {@code type}, which the generator read or wrote. */
    private static void edit(Path root, TypeName type, String from, String to) throws IOException {
        Path file = Compilation.sourceFile(root, type);
        String text = Files.readString(file);
        assertEquals(2, text.split(Pattern.quote(from), 2).length, text);
        Files.writeString(file, text.replace(from, to));
    }

    private static void assertErrors(Compilation.Result result, String... errors) {
        assertEquals(List.of(errors), result.errors(), result.describe());
    }
}
