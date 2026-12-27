package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Every claim a manifest makes about this compilation is checked against the declarations javac has: who wrote it,
 * that nothing is described twice, that each vocabulary annotation and each symbol type exists and carries the metadata
 * the manifest repeats, and that each exported member is still declared. The first claim that does not hold refuses
 * the whole manifest, once, as SG602, in words that name the claim. {@link ManifestDiscoveryTest} covers the manifest
 * that is missing or unreadable, and the enums and the methods edited after the generation.
 */
class StaleClaimsTest {

    private static final TypeName DOC_ACTIONS_REFS = new TypeName("fx.DocActionsRefs");
    private static final TypeName OWNERS = new TypeName("fx.Owners");

    private static final TypeName PUBLISH = new TypeName("fx.DocActionsRefs.Publish");

    @Test
    void refusesAnIndexAnotherToolVersionWrote() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.local(prepared, (ExportIndex index) -> new ExportIndex(index.schemaVersion(),
                new ToolVersion("0.0.0-another"), index.compilationId(), index.model(), index.annotationTypes()));

        assertRefused(prepared, "carries the index of fx:test:main, written by StateGraph 0.0.0-another, but this"
                + " processor is StateGraph " + ToolVersion.current());
    }

    @Test
    void refusesAMachineTwoIndexesDescribe() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.dependency(prepared, (ExportIndex local) ->
                ManifestEdits.index(local, local.model().graphs(), List.of(), List.of()));

        assertRefused(prepared, "describes the machine fx.Docs twice");
    }

    @Test
    void refusesASymbolTwoIndexesDescribe() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.dependency(prepared, (ExportIndex local) ->
                ManifestEdits.index(local, List.of(), local.model().symbols(), List.of()));

        assertRefused(prepared, "describes the symbol " + PUBLISH + " twice");
    }

    @Test
    void refusesAListedTypeThatIsNoAnnotation() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.local(prepared, (ExportIndex index) -> ManifestEdits.index(index, index.model().graphs(),
                index.model().symbols(), List.of(new TypeName("fx.Doc"))));

        assertRefused(prepared, "lists the annotation type fx.Doc, which this compilation does not declare as an"
                + " annotation");
    }

    @Test
    void refusesAListedAnnotationNoGenerationWrote() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(new TypeName("fx.Own"),
                "package fx;\npublic final class Own {\n    public @interface Mark { }\n}\n");
        Compilation.Prepared prepared = Compilation.prepare(sources);
        ManifestEdits.local(prepared, (ExportIndex index) -> ManifestEdits.index(index, index.model().graphs(),
                index.model().symbols(), List.of(new TypeName("fx.Own.Mark"))));

        assertRefused(prepared, "lists fx.Own.Mark as generated vocabulary, but that type carries no"
                + " @GeneratedVocabulary metadata");
    }

    @Test
    void refusesTheVocabularyOfAMachineTheIndexLeavesOut() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.local(prepared, (ExportIndex index) -> ManifestEdits.index(index, List.of(),
                index.model().symbols(), List.of(new TypeName("fx.DocsGraph.Transition"))));

        assertRefused(prepared, "lists fx.DocsGraph.Transition, whose machine fx.Docs it does not describe");
    }

    @Test
    void refusesTheVocabularyOfAPairTheMachineNoLongerDeclares() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.watching());
        ManifestEdits.local(prepared, (ExportIndex index) -> ManifestEdits.index(index,
                index.model().graphs().stream().map(StaleClaimsTest::withoutPeers).toList(), index.model().symbols(),
                List.of(new TypeName("fx.DocsPages.Watch"))));

        assertRefused(prepared, "lists fx.DocsPages.Watch, whose peer fx.Pages is not a peer of fx.Docs");
    }

    @Test
    void refusesASymbolNoSourceDeclares() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.symbol(prepared, PUBLISH, (SymbolDescriptor symbol) ->
                new SymbolDescriptor(new TypeName("fx.DocActionsRefs.Retired"), symbol.host(), symbol.member(),
                symbol.kinds(), symbol.candidates(), symbol.property(), symbol.origin()));

        assertRefused(prepared,
                "describes the symbol fx.DocActionsRefs.Retired, which this compilation does not declare");
    }

    @Test
    void refusesASymbolWhoseTypeCarriesNoMetadata() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.generated(prepared, DOC_ACTIONS_REFS, (String source) -> source.replaceAll(
                "@io\\.github\\.graphmaquina\\.annotation\\.internal\\.GeneratedSymbol\\([^)]*\\)", ""));

        assertRefused(prepared, "describes " + PUBLISH + " as a generated symbol, but that type carries no"
                + " @GeneratedSymbol metadata");
    }

    @Test
    void refusesASymbolWhoseTypeNamesAnotherHost() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.generated(prepared, DOC_ACTIONS_REFS, (String source) ->
                source.replace("host = fx.DocActions.class", "host = fx.Doc.class"));

        assertRefused(prepared,
                "describes " + PUBLISH + " on the host fx.DocActions, but that type names fx.Doc");
    }

    /**
     * A host is a class: a type that is none is named as Java spells it, so the diagnostic still says what is wrong.
     */
    @Test
    void refusesASymbolWhoseTypeNamesAHostThatIsNoClass() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.generated(prepared, DOC_ACTIONS_REFS, (String source) ->
                source.replace("host = fx.DocActions.class", "host = fx.DocActions[].class"));

        assertRefused(prepared,
                "describes " + PUBLISH + " on the host fx.DocActions, but that type names fx.DocActions[]");
    }

    @Test
    void refusesASymbolWhoseTypeNamesAnotherMember() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.generated(prepared, DOC_ACTIONS_REFS, (String source) ->
                source.replace("member = \"publish\"", "member = \"release\""));

        assertRefused(prepared, "describes " + PUBLISH + " as the member publish, but that type names release");
    }

    @Test
    void refusesASymbolWhoseTypeDeclaresOtherRoles() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.symbol(prepared, PUBLISH, (SymbolDescriptor symbol) -> new SymbolDescriptor(
                symbol.qualifiedName(), symbol.host(), symbol.member(), Set.of(SymbolKind.ACTION, SymbolKind.GUARD),
                symbol.candidates(), symbol.property(), symbol.origin()));

        assertRefused(prepared,
                "gives " + PUBLISH + " the roles [ACTION, GUARD], but that type declares [ACTION]");
    }

    /** A role that only another version of the library has is reported by its name, not looked up in this one's. */
    @Test
    void refusesASymbolWhoseTypeDeclaresARoleThisProcessorDoesNotKnow() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(new TypeName("io.github.graphmaquina.annotation.internal.SymbolKind"), """
                package io.github.graphmaquina.annotation.internal;

                public enum SymbolKind { ACTION, GUARD, HOOK, CONDITION, PROPERTY, LOOKUP, TIMER }
                """);
        Compilation.Prepared prepared = Compilation.prepare(sources);
        ManifestEdits.generated(prepared, DOC_ACTIONS_REFS, (String source) ->
                source.replace("SymbolKind.ACTION", "SymbolKind.TIMER"));

        assertRefused(prepared, "gives " + PUBLISH + " the roles [ACTION], but that type declares [TIMER]");
    }

    @Test
    void refusesAPropertyWhoseGetterWasRenamed() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.original(prepared, FxTypes.DOC,
                (String source) -> source.replace("String id()", "String code()"));

        assertRefused(prepared, "describes fx.DocRefs.Id over fx.Doc.id, which that type no longer declares");
    }

    /** A field of the method's own name and result is not that method, so the method's new signature still shows. */
    @Test
    void refusesAChangedMethodBesideAFieldOfItsNameAndResult() {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.original(prepared, FxTypes.DOC_ACTIONS, (String source) -> source
                .replace("context) {", "context, String note) {")
                .replace("public final class DocActions {",
                        "public final class DocActions {\n    public ActionOutcome publish;"));

        assertRefused(prepared, "describes " + PUBLISH + " over fx.DocActions.publish["
                + "io.github.graphmaquina.api.TransitionContext<fx.Doc, fx.DocStatus, fx.DocTransition>] returning"
                + " io.github.graphmaquina.api.ActionOutcome, which that type no longer declares with the same"
                + " signature");
    }

    /**
     * A marked method replaced by a field of its name and type is still declared, so the manifest holds, and the export
     * itself is what is refused: a role is a method's.
     */
    @Test
    void reportsAMethodReplacedByAFieldAsAnExportThatIsNoLongerOne() {
        String original = """
                package fx;
                import java.util.Optional;
                public final class Owners {
                    @io.github.graphmaquina.annotation.GraphLookup
                    public Optional<String> owner() { return Optional.empty(); }
                }
                """;
        Compilation.Prepared prepared = Compilation.prepare(Map.of(OWNERS, original));
        ManifestEdits.original(prepared, OWNERS, (String source) -> source
                .replace("    @io.github.graphmaquina.annotation.GraphLookup\n", "")
                .replace("owner() { return Optional.empty(); }", "owner = Optional.empty();"));

        Compilation.Result result = Compilation.compileWithoutLifecycle(prepared, List.of());

        assertEquals(List.of("[" + DiagnosticCode.SG604 + "] fx.OwnersRefs.Owner exports fx.Owners.owner with 0"
                + " parameters, which that type no longer declares as a graph member"), result.errors(),
                result.describe());
    }

    /**
     * An enum javac cannot find that the facade still passes to {@code Machine} is told apart from one the facade
     * no longer uses, whatever annotations the facade writes on it.
     */
    @Test
    void namesAMissingStateEnumTheFacadeStillUsesThroughItsTypeAnnotations() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(new TypeName("fx.Mark"), """
                package fx;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                @Target(ElementType.TYPE_USE)
                public @interface Mark { }
                """);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("Machine<Doc, DocStatus, DocTransition>",
                "Machine<Doc, fx.@Mark DocStatus, DocTransition>"));
        Compilation.Prepared prepared = Compilation.prepare(sources);
        ManifestEdits.original(prepared, FxTypes.DOC_STATUS, (String source) -> "package fx;\n");

        assertRefused(prepared, "describes the machine fx.Docs over the state enum fx.DocStatus, which that machine"
                + " passes to Machine but this compilation's classpath does not declare: add the dependency that"
                + " declares that type to this compilation's classpath, or rebuild the producer through the complete"
                + " lifecycle if its own artifact should carry it");
    }

    @Test
    void acceptsAnUnchangedMethodThatTakesAnArray() {
        Compilation.Result result = Compilation.compileTyped(Map.of(FxTypes.HOOKS, """
                package fx;
                public final class Hooks {
                    @io.github.graphmaquina.annotation.GraphHook
                    public void notified(String[][] values) { }
                }
                """));

        assertTrue(result.success(), result.describe());
    }

    /** {@code graph} as a machine that declares no peer. */
    private static GraphDescriptor withoutPeers(GraphDescriptor graph) {
        return new GraphDescriptor(graph.facade(), graph.packageName(), graph.entityType(), graph.stateType(),
                graph.states(), graph.transitionType(), graph.transitions(), List.of(), graph.origin());
    }

    /**
     * Compiles {@code prepared} and expects one diagnostic of this processor: its manifest, refused for {@code why}.
     */
    private static void assertRefused(Compilation.Prepared prepared, String why) {
        Compilation.Result result = Compilation.compileWithoutLifecycle(prepared, List.of());

        List<String> reported = new ArrayList<>(result.errors());
        reported.removeIf((String error) -> !error.startsWith("[SG"));
        assertEquals(List.of("[" + DiagnosticCode.SG602 + "] the annotation manifest "
                + prepared.generation().annotationManifest() + " " + why), reported, result.describe());
    }
}
