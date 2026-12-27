package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.Bootstrap;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacCode;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the vocabulary emitted for ordered pairs of local machines: the owner's enums and the peer's enum
 * are used where the specification places them, a rule executes a transition of the owner, the watch repeats
 * through its container, every optional array may be omitted, the owner of a peer is read through a property or
 * found through an exported lookup, a machine has such a vocabulary over each peer it declares and over no other
 * machine, a peer a dependency describes is typed from its descriptor, an unknown peer is refused, and an empty model
 * still carries its compilation.
 */
class WatchVocabularyTest {

    /** A machine that is a peer of {@link Fx#DOCS} and declares none itself. */
    private static final TypeName NOTES = new TypeName("fx.Notes");
    /** A machine of another package, which only a dependency can declare. */
    private static final TypeName BILLS = new TypeName("other.Bills");
    private static final StateName OPEN = new StateName("OPEN");

    @TempDir
    Path directory;

    private static final Map<TypeName, String> ORIGINALS = originals();

    private static Map<TypeName, String> originals() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putDocAndPageEnums(sources);
        putDocAndPageEntities(sources);
        putMachinesAndConditions(sources);
        putLookups(sources);
        return Map.copyOf(sources);
    }

    private static void putDocAndPageEnums(Map<TypeName, String> sources) {
        sources.put(Fx.DOC_STATUS, """
            package fx;
            public enum DocStatus { DRAFT, REVIEW, PUBLISHED }
            """);
        sources.put(new TypeName("fx.PageStatus"), """
            package fx;
            public enum PageStatus { OPEN, CLOSED }
            """);
        sources.put(Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION);
        sources.put(new TypeName("fx.PageTransition"), """
            package fx;
            public enum PageTransition { OPEN_PAGE, CLOSE_PAGE }
            """);
    }

    private static void putDocAndPageEntities(Map<TypeName, String> sources) {
        sources.put(Fx.DOC, """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.List;
            public class Doc {
                @GraphProperty
                private DocStatus status;
                @GraphProperty
                private List<Page> pages;
                public DocStatus status() { return status; }
                public List<Page> pages() { return pages; }
            }
            """);
        sources.put(new TypeName("fx.Page"), """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public class Page {
                @GraphProperty
                private PageStatus status;
                @GraphProperty
                private Doc doc;
                public PageStatus status() { return status; }
                public Doc doc() { return doc; }
            }
            """);
    }

    private static void putMachinesAndConditions(Map<TypeName, String> sources) {
        sources.put(Fx.DOCS, """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            @GraphPeers(Pages.class)
            public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
            """);
        sources.put(Fx.PAGES, """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            public interface Pages extends Machine<Page, PageStatus, PageTransition> {}
            """);
        sources.put(new TypeName("fx.DocConditions"), """
            package fx;
            import io.github.graphmaquina.annotation.GraphCondition;
            import java.util.Collection;
            public class DocConditions {
                @GraphCondition
                public boolean everyPageClosed(Doc doc, Collection<Page> pages) { return pages.isEmpty(); }
            }
            """);
    }

    /** A host whose exported lookup finds the document of a page, as a watch's {@code ownerLookup} names it. */
    private static void putLookups(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.DocLookups"), """
            package fx;
            import io.github.graphmaquina.annotation.GraphLookup;
            import java.util.Optional;
            public class DocLookups {
                @GraphLookup
                public static Optional<Doc> docOf(Page page) { return Optional.ofNullable(page.doc()); }
            }
            """);
    }

    /** The two elements of a {@code Watch} that find the owner of a peer, exactly as the vocabulary declares them. */
    private static final String OWNER_ELEMENTS = ""
        + "        /** {@return the property of a peer that reads its owner, as an {@code Optional}, empty for a peer"
        + " without one, or as the owner itself, never null; at most one, and a watch declares exactly one of owner"
        + " and ownerLookup} */\n"
        + "        java.lang.Class<? extends io.github.graphmaquina.symbol.PropertySymbol>[] owner() default {};\n"
        + "        /** {@return the exported lookup that finds the owner of a peer, {@code Optional<Owner> name(Peer)},"
        + " empty for a peer without one; at most one, and a watch declares exactly one of owner and ownerLookup}"
        + " */\n"
        + "        java.lang.Class<? extends io.github.graphmaquina.symbol.LookupSymbol>[] ownerLookup() default {};\n";

    /** Repeats the watch and, across its three rules, omits each optional array in some and fills it in another. */
    private static final Map<TypeName, String> USAGE = Map.of(new TypeName("use.WatchUsage"), """
        package use;
        @fx.DocsPages.Watch(
                state = fx.DocStatus.REVIEW,
                peers = fx.DocRefs.Pages.class,
                owner = fx.PageRefs.Doc.class,
                rules = {
                    @fx.DocsPages.When(
                            condition = fx.DocConditionsRefs.EveryPageClosed.class,
                            transition = fx.DocTransition.PUBLISH),
                    @fx.DocsPages.When(allIn = fx.PageStatus.CLOSED, transition = fx.DocTransition.PUBLISH)
                })
        @fx.DocsPages.Watch(
                state = fx.DocStatus.DRAFT,
                peers = fx.DocRefs.Pages.class,
                owner = fx.PageRefs.Doc.class,
                rules = @fx.DocsPages.When(
                        anyIn = {fx.PageStatus.OPEN, fx.PageStatus.CLOSED},
                        noneIn = fx.PageStatus.OPEN,
                        transition = fx.DocTransition.SUBMIT))
        public interface WatchUsage {}
        """);

    @Test
    void emitsAPairVocabularyThatUsesBothEnumsAndRepeatsThroughItsContainer() {
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), Requests.COMPILATION);

        String watch = content(emitted, Fx.DOCS_PAGES);
        assertTrue(watch.contains("machine = fx.Docs.class, peer = fx.Pages.class"), watch);
        assertTrue(watch.contains("fx.DocStatus state();"), watch);
        assertTrue(watch.contains("fx.DocTransition transition();"), watch);
        assertTrue(watch.contains("fx.PageStatus[] allIn() default {};"), watch);
        assertTrue(watch.contains("java.lang.Class<? extends io.github.graphmaquina.symbol.ConditionSymbol>[] "
                + "condition() default {};"), watch);
        assertTrue(watch.contains("@java.lang.annotation.Repeatable(DocsPages.Watches.class)"), watch);
        assertTrue(watch.contains("@java.lang.annotation.Target({})"), watch);

        SourceFiles.Compilation compilation = compile(emitted, USAGE);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertEquals(List.of(), compilation.messages());
    }

    /**
     * {@code owner} and {@code ownerLookup} each hold one symbol at most and default to none, so a watch that finds its
     * owner through a lookup omits {@code owner}; whether it declares exactly one of them is the processor's to check.
     */
    @Test
    void declaresTheOwnerOfAPeerAsAPropertyOrAnExportedLookup() {
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), Requests.COMPILATION);

        String watch = content(emitted, Fx.DOCS_PAGES);
        assertTrue(watch.contains(OWNER_ELEMENTS), watch);
        SourceFiles.Compilation compilation = compile(emitted, Map.of(new TypeName("use.LookupUsage"), """
            package use;
            @fx.DocsPages.Watch(
                    state = fx.DocStatus.REVIEW,
                    peers = fx.DocRefs.Pages.class,
                    ownerLookup = fx.DocLookupsRefs.DocOf.class,
                    rules = @fx.DocsPages.When(allIn = fx.PageStatus.CLOSED, transition = fx.DocTransition.PUBLISH))
            public interface LookupUsage {}
            """));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertEquals(List.of(), compilation.messages());
    }

    /** A rule moves the owner, so only the owner's own identifiers type its {@code transition}. */
    @Test
    void refusesATransitionOfThePeerInTheOwnerSlotOfARule() {
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), Requests.COMPILATION);

        SourceFiles.Compilation compilation = compile(emitted, Map.of(new TypeName("use.WrongTransition"), """
            package use;
            @fx.DocsPages.Watch(
                    state = fx.DocStatus.REVIEW,
                    peers = fx.DocRefs.Pages.class,
                    owner = fx.PageRefs.Doc.class,
                    rules = @fx.DocsPages.When(
                            allIn = fx.PageStatus.CLOSED,
                            transition = fx.PageTransition.CLOSE_PAGE))
            public interface WrongTransition {}
            """));

        assertFalse(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertTrue(compilation.codes().stream().allMatch(JavacCode::isError),
                () -> String.valueOf(compilation.codes()));
    }

    /**
     * A machine has the vocabulary of each pair it declares, its watch annotations first and its sub-machine
     * annotations after them, and no pair it does not declare has one: here {@code Docs} declares {@code Pages}
     * and {@code Notes}, {@code Pages} declares {@code Docs}, and {@code Notes} declares no peer.
     */
    @Test
    void namesTheAnnotationsOfEveryOrderedPairAMachineDeclaresAndOfNoOther() {
        GenerationModel model = new GenerationModel(List.of(graph(Fx.DOCS, List.of(Fx.PAGES, NOTES)),
                graph(NOTES, List.of()), graph(Fx.PAGES, List.of(Fx.DOCS))), List.of());

        List<TypeName> pairs = ApiEmitter.annotationTypes(model).stream()
                .filter((TypeName name) -> !name.value().contains("Graph.")).toList();

        assertEquals(List.of(
                new TypeName("fx.DocsPages.Watch"), new TypeName("fx.DocsPages.Watches"),
                new TypeName("fx.DocsPages.When"), new TypeName("fx.DocsPages.Submachine"),
                new TypeName("fx.DocsPages.Submachines"), new TypeName("fx.DocsPages.Exit"),
                new TypeName("fx.DocsNotes.Watch"), new TypeName("fx.DocsNotes.Watches"),
                new TypeName("fx.DocsNotes.When"), new TypeName("fx.DocsNotes.Submachine"),
                new TypeName("fx.DocsNotes.Submachines"), new TypeName("fx.DocsNotes.Exit"),
                new TypeName("fx.PagesDocs.Watch"), new TypeName("fx.PagesDocs.Watches"),
                new TypeName("fx.PagesDocs.When"), new TypeName("fx.PagesDocs.Submachine"),
                new TypeName("fx.PagesDocs.Submachines"), new TypeName("fx.PagesDocs.Exit")), pairs);
    }

    @Test
    void reportsAPeerThatIsNotALocalMachineAtTheOwnerOrigin() {
        GraphDescriptor owner = new GraphDescriptor(Fx.DOCS, Fx.PACKAGE,
                Fx.RENDERED_DOC, Fx.DOC_STATUS, List.of(Fx.DRAFT),
                Fx.DOC_TRANSITION, List.of(Fx.SUBMIT),
                List.of(BILLS), new SourceLocation(Fx.DOCS_PATH, 7L, 1L));
        CodegenException failure = assertThrows(CodegenException.class,
                () -> ApiEmitter.emit(new GenerationModel(List.of(owner), List.of()),
                Requests.COMPILATION));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals(Fx.DOCS_PATH, failure.location().orElseThrow().path());
        assertEquals("the peer machine other.Bills declared by fx.Docs is not a @GenerateGraphApi machine of this"
                + " compilation or of a dependency export index", failure.getMessage());
    }

    /**
     * A peer that a dependency export index describes is typed from that descriptor: the pair vocabulary is emitted in
     * the owner's package over the peer's own state enum, and the peer's own vocabulary, which its producer
     * published, is not emitted again.
     */
    @Test
    void emitsThePairVocabularyOverAPeerOfADependency() {
        GraphDescriptor owner = graph(Fx.DOCS, List.of(BILLS));
        GraphDescriptor bills = new GraphDescriptor(BILLS, new PackageName("other"),
                new RenderedType("other.Bill"), new TypeName("other.BillStatus"),
                List.of(OPEN, new StateName("PAID")), new TypeName("other.BillTransition"),
                List.of(new TransitionName("PAY")), List.of(),
                new SourceLocation(new SourcePath("src/main/java/other/Bills.java"), 3L, 1L));
        GenerationModel model = new GenerationModel(List.of(owner), List.of());

        List<GeneratedSource> emitted = ApiEmitter.emit(model, List.of(bills),
                Requests.COMPILATION);

        TypeName pair = new TypeName("fx.DocsBills");
        assertEquals(List.of(Fx.DOCS_GRAPH, pair),
                emitted.stream().map(GeneratedSource::qualifiedName)
                .filter((TypeName name) -> !name.value().startsWith("io.github.graphmaquina.generated.")).toList());
        assertTrue(content(emitted, pair).contains("other.BillStatus[] allIn() default {};"),
                content(emitted, pair));
        assertTrue(ApiEmitter.annotationTypes(model, List.of(bills)).contains(new TypeName("fx.DocsBills.Watch")));
    }

    @Test
    void emitsTheCompilationCarrierEvenForAnEmptyModel() {
        List<GeneratedSource> emitted = ApiEmitter.emit(new GenerationModel(List.of(), List.of()),
                new CompilationId("io.github.graphmaquina:empty:main"));

        assertEquals(1, emitted.size(), () -> String.valueOf(emitted));
        GeneratedSource carrier = emitted.get(0);
        assertTrue(carrier.qualifiedName().value()
                        .startsWith("io.github.graphmaquina.generated.bootstrap.GraphCompilation"),
                carrier.qualifiedName()::value);
        assertTrue(carrier.content().contains("@GraphCompilation(\"io.github.graphmaquina:empty:main\")"),
                carrier.content());

        List<Path> files = write(Folder.GENERATED.in(directory), emitted);
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /** The machine {@code facade}, of package {@code fx}, over enums of its own, declaring {@code peers}. */
    private static GraphDescriptor graph(TypeName facade, List<TypeName> peers) {
        return new GraphDescriptor(facade, Fx.PACKAGE, new RenderedType(facade + "Entity"),
                new TypeName(facade + "Status"), List.of(OPEN),
                new TypeName(facade + "Transition"), List.of(new TransitionName("CLOSE")), peers,
                new SourceLocation(SourcePath.of(SourceFiles.source(Path.of(""), facade)), 1L, 1L));
    }

    private GenerationModel model() {
        Path sources = Folder.SOURCES.in(directory);
        SourceFiles.write(sources, ORIGINALS);
        return Bootstrap.inspect(Requests.of(directory, sources, Requests.COMPILATION));
    }

    private SourceFiles.Compilation compile(List<GeneratedSource> emitted, Map<TypeName, String> usage) {
        List<Path> files = new ArrayList<>(SourceFiles.write(Folder.SOURCES.in(directory), ORIGINALS));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), usage));
        files.addAll(write(Folder.GENERATED.in(directory), emitted));
        return SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
    }

    private static List<Path> write(Path root, List<GeneratedSource> emitted) {
        List<Path> written = new ArrayList<>();
        for (GeneratedSource source : emitted) {
            Path file = SourceFiles.source(root, source.qualifiedName());
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.content(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            written.add(file);
        }
        return written;
    }

    private static String content(List<GeneratedSource> emitted, TypeName type) {
        return emitted.stream().filter((GeneratedSource source) -> source.qualifiedName().equals(type)).findFirst()
                .orElseThrow().content();
    }
}
