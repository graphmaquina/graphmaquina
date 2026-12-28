package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What a {@code @StateGraphs} set must hold. A set that is not a top-level interface extending {@code Machines} is
 * refused as {@code SG502}. An accessor that takes an argument or returns no machine, a machine held twice, a
 * watch whose peer the set lacks, two machines over one entity and state enum, a set without a machine and an
 * accessor that would collide with the companion's own {@code builder()} are refused as {@code SG510}; the last is
 * checked only once nothing else is wrong with the set. A machine with errors adds no error to its set.
 */
class SetErrorsTest {

    private static final TypeName DESK_RUNTIME = new TypeName("fx.DeskRuntime");

    /** The two accessors of the shared set, and one that holds the pages under the name of a companion's method. */
    private static final String DOCS = "Docs docs();";
    private static final String PAGES = FacadeTexts.PAGES_ACCESSOR.strip();
    private static final String BUILDER = "Pages builder();";

    /** An accessor that takes a parameter, as none may. */
    private static final String DOCS_OF_A_NAME = "Docs docs(String name);";

    /** The whole body of the shared set. */
    private static final String ACCESSORS = "    " + DOCS + "\n" + FacadeTexts.PAGES_ACCESSOR;

    private static Compilation.Result library(String source) {
        return Compilation.compileTyped(Fixtures.withLibrary(Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH),
                Fixtures.DOCS_BODY, source));
    }

    @Test
    void validSetIsAccepted() {
        Compilation.Result result = library(Fixtures.LIBRARY);
        assertTrue(result.success(), result.describe());
    }

    @Test
    void sg502NotAnInterfaceOrNotMachines() {
        assertTrue(library(Fixtures.LIBRARY.replace(FacadeTexts.LIBRARY_DECLARATION,
                "public abstract class Library implements Machines")).hasError(DiagnosticCode.SG502));
        assertTrue(library(Fixtures.LIBRARY.replace(" extends Machines", "")).hasError(DiagnosticCode.SG502));
    }

    @Test
    void sg502NestedSetIsRejectedAndGeneratesNothing() {
        Map<TypeName, String> sources = Fixtures.withPages(Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH),
                Fixtures.DOCS_BODY);
        sources.put(FxTypes.HOLDER, """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                public final class Holder {
                    @StateGraphs
                    public interface Library extends Machines {
                        Docs docs();
                        Pages pages();
                    }
                }
                """);
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.hasError(DiagnosticCode.SG502), result.describe());
        assertFalse(result.hasGenerated(FxTypes.LIBRARY_RUNTIME), result.describe());
    }

    /** A set of the wrong shape is refused for its shape alone, not also for holding no machine. */
    @Test
    void sg502ASetOfTheWrongShapeIsNotAlsoReportedAsEmpty() {
        String set = "@io.github.graphmaquina.annotation.StateGraphs public interface Library";

        Compilation.Result noMachines = Compilation.compileTyped(Map.of(FxTypes.LIBRARY,
                Fixtures.PACKAGE + set + " { }\n"));
        Compilation.Result nested = Compilation.compileTyped(Map.of(FxTypes.HOLDER,
                "package fx;\npublic final class Holder {\n    " + set
                        + " extends io.github.graphmaquina.api.Machines { }\n}\n"));

        assertEquals(List.of("[" + DiagnosticCode.SG502 + "] Library must be an interface extending Machines"),
                noMachines.errors(), noMachines.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG502 + "] Library must be a top-level interface extending Machines:"
                + " the generated companion lives next to it in the package"), nested.errors(), nested.describe());
    }

    @Test
    void sg510AccessorShapeDuplicatesAndMissingPeer() {
        assertTrue(library(Fixtures.LIBRARY.replace(DOCS, DOCS_OF_A_NAME))
                .hasError(DiagnosticCode.SG510));
        assertTrue(library(Fixtures.LIBRARY.replace(DOCS, "String docs();")).hasError(DiagnosticCode.SG510));
        assertTrue(library(Fixtures.LIBRARY.replace(PAGES, PAGES + "\n    Pages more();"))
                .hasError(DiagnosticCode.SG510));
        Compilation.Result missingPeer = library(Fixtures.LIBRARY.replace(FacadeTexts.PAGES_ACCESSOR, ""));
        assertTrue(missingPeer.hasError(DiagnosticCode.SG510), missingPeer.describe());
        assertTrue(missingPeer.errors().get(0).contains("Pages"), missingPeer.describe());
        assertTrue(library(Fixtures.LIBRARY.replace(ACCESSORS, "")).hasError(DiagnosticCode.SG510));
    }

    /**
     * A registry refuses two machines that write the same entity and state enum, whether their transition
     * catalogues differ or not, so a set holding two of them could never be built: it is refused where its
     * second accessor declares the second machine.
     */
    @Test
    void sg510TwoMachinesWritingTheSameEntityAndStateEnum() {
        Map<TypeName, String> catalogues = Fixtures.withDocs(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY);
        catalogues.put(FxTypes.REVIEW_TRANSITION,
                "package fx;\npublic enum ReviewTransition { SEND, ACCEPT, SHELVE }\n");
        catalogues.put(FxTypes.REVIEWS, """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.DocStatus.*;
                import static fx.ReviewTransition.*;
                @GenerateGraphApi(reasons = Refusal.class)
                @ReviewsGraph.Definition(initial = DRAFT, terminals = ARCHIVED, \
                state = DocRefs.Status.class, id = DocRefs.Id.class)
                @ReviewsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SENT)
                @ReviewsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_ACCEPTED)
                @ReviewsGraph.StatePolicy(state = PUBLISHED, otherwise = Refusal.PUBLISHED_SHELVED)
                public interface Reviews extends Machine<Doc, DocStatus, ReviewTransition> {
                    @ReviewsGraph.Transition(id = SEND, from = DRAFT, to = REVIEW)
                    Outcome<Doc, DocStatus, ReviewTransition> send(Doc doc);
                    @ReviewsGraph.Transition(id = ACCEPT, from = REVIEW, to = PUBLISHED)
                    Outcome<Doc, DocStatus, ReviewTransition> accept(Doc doc);
                    @ReviewsGraph.Transition(id = SHELVE, from = PUBLISHED, to = ARCHIVED)
                    Outcome<Doc, DocStatus, ReviewTransition> shelve(Doc doc);
                }
                """);
        catalogues.put(FxTypes.DESK, """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                @StateGraphs
                public interface Desk extends Machines {
                    Docs docs();
                    Reviews reviews();
                }
                """);
        Compilation.Result different = Compilation.compileTyped(catalogues);
        assertEquals(1, different.countError(DiagnosticCode.SG510), different.describe());
        assertTrue(different.errors().get(0).contains("reviews") && different.errors().get(0).contains("docs"),
                different.describe());
        assertFalse(different.hasGenerated(DESK_RUNTIME), different.describe());

        Map<TypeName, String> same = Fixtures.withDocs(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY);
        same.put(new TypeName("fx.Copies"), Fixtures.docsNamed(new SimpleName("Copies"), same.get(FxTypes.DOCS))
                .replace("DocsGraph", "CopiesGraph"));
        same.put(FxTypes.DESK, catalogues.get(FxTypes.DESK)
                .replace(FacadeTexts.REVIEWS_ACCESSOR.strip(), "Copies copies();"));
        Compilation.Result identical = Compilation.compileTyped(same);
        assertEquals(1, identical.countError(DiagnosticCode.SG510), identical.describe());
        assertFalse(identical.hasGenerated(DESK_RUNTIME), identical.describe());
    }

    /**
     * The second machine over an entity and state enum is refused for that alone: the peer it watches is not asked
     * of a set that will not hold it.
     */
    @Test
    void sg510ASecondMachineOverTheSameStateIsNotAskedForItsPeers() {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.DRAFTS, """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.DocStatus.*;
                import static fx.DocTransition.*;
                @GenerateGraphApi(reasons = Refusal.class)
                @DraftsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DraftsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SENT_TO_REVIEW)
                @DraftsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_PUBLISHED)
                public interface Drafts extends Machine<Doc, DocStatus, DocTransition> {
                    @DraftsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                    Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                    @DraftsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                }
                """);
        sources.put(FxTypes.LIBRARY, Fixtures.LIBRARY.replace(ACCESSORS,
                "    Drafts drafts();\n    Docs docs();\n"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG510 + "] docs holds Docs, which writes the state of Doc with"
                + " DocStatus as drafts already does: a registry holds one machine per entity and state enum, whatever"
                + " its transitions"), result.errors(), result.describe());
    }

    /**
     * An accessor is a member of the set companion too. One named like a field the companion declares only
     * renames that private field, while one whose signature is the companion's own static {@code builder()},
     * which takes nothing for a synchronous set without dependencies, cannot be declared next to it; the refusal
     * names that companion.
     */
    @Test
    void sg510AnAccessorCollidingWithTheCompanionsBuilderAndRenamedFieldsOtherwise() {
        Compilation.Result builder = synchronousLibrary(BUILDER);
        assertFalse(builder.success(), builder.describe());
        assertEquals(1, builder.countError(DiagnosticCode.SG510), builder.describe());
        assertTrue(builder.errors().get(0).contains("[" + DiagnosticCode.SG510
                + "] builder() is the static builder() the generated"
                + " LibraryRuntime declares"), builder.describe());
        assertFalse(builder.hasGenerated(FxTypes.LIBRARY_RUNTIME), builder.describe());

        Compilation.Result registry = synchronousLibrary("Pages machineRegistry();");
        assertTrue(registry.success(), registry.describe());

        Compilation.Result overload = library(Fixtures.LIBRARY.replace(PAGES, BUILDER));
        assertTrue(overload.success(), overload.describe());
    }

    /** A set holding only Pages, a synchronous machine without dependencies, under {@code accessor}. */
    private static Compilation.Result synchronousLibrary(String accessor) {
        Map<TypeName, String> sources = Fixtures.withPages(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY);
        sources.put(FxTypes.LIBRARY,
                Fixtures.LIBRARY.replace(ACCESSORS, "    " + accessor + "\n"));
        return Compilation.compileTyped(sources);
    }

    /**
     * Neither as a missing machine nor through what the set's companion would declare without it: Docs is
     * asynchronous and has an instance dependency, so with Docs valid the companion's {@code builder(...)} takes both,
     * and an accessor named {@code builder} is only an overload of it.
     */
    @Test
    void aMachineWithErrorsDoesNotAddSetErrors() {
        Compilation.Result result = Compilation.compileTyped(Fixtures.withLibrary(
                Fixtures.DOCS_HEADER_WITH_A_STATE_TWICE.with(Fixtures.DOCS_WATCH), Fixtures.DOCS_BODY,
                Fixtures.LIBRARY));
        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG102), result.describe());

        Compilation.Result builder = Compilation.compileTyped(Fixtures.withLibrary(
                Fixtures.DOCS_HEADER_WITH_A_STATE_TWICE, Fixtures.DOCS_BODY,
                Fixtures.LIBRARY.replace(PAGES, BUILDER)));
        assertEquals(1, builder.errors().size(), builder.describe());
        assertTrue(builder.hasError(DiagnosticCode.SG102), builder.describe());
    }

    /**
     * What the companion's {@code builder(...)} takes is known only once every accessor of the set holds a machine
     * it builds: here {@code docs} takes an argument, and the asynchronous Docs it returns, which has an instance
     * dependency, is held by no accessor yet. The accessor named {@code builder} is not reported as well.
     */
    @Test
    void aBuilderAccessorIsNotReportedBesideAnotherErrorOfTheSet() {
        Compilation.Result result = library(Fixtures.LIBRARY.replace(DOCS, DOCS_OF_A_NAME)
                .replace(PAGES, BUILDER));

        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.errors().get(0).contains("[" + DiagnosticCode.SG510
                + "] docs must be a no-argument accessor"), result.describe());
    }
}
