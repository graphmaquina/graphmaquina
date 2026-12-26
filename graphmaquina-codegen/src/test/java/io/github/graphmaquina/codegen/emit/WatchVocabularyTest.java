package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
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

    @TempDir
    Path directory;

    private static final Map<String, String> ORIGINALS = originals();

    private static Map<String, String> originals() {
        Map<String, String> sources = new LinkedHashMap<>();
        putDocAndPageEnums(sources);
        putDocAndPageEntities(sources);
        putMachinesAndConditions(sources);
        putLookups(sources);
        return Map.copyOf(sources);
    }

    private static void putDocAndPageEnums(Map<String, String> sources) {
        sources.put("fx.DocStatus", """
            package fx;
            public enum DocStatus { DRAFT, REVIEW, PUBLISHED }
            """);
        sources.put("fx.PageStatus", """
            package fx;
            public enum PageStatus { OPEN, CLOSED }
            """);
        sources.put("fx.DocTransition", """
            package fx;
            public enum DocTransition { SUBMIT, PUBLISH, ARCHIVE }
            """);
        sources.put("fx.PageTransition", """
            package fx;
            public enum PageTransition { OPEN_PAGE, CLOSE_PAGE }
            """);
    }

    private static void putDocAndPageEntities(Map<String, String> sources) {
        sources.put("fx.Doc", """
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
        sources.put("fx.Page", """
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

    private static void putMachinesAndConditions(Map<String, String> sources) {
        sources.put("fx.Docs", """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            @GraphPeers(Pages.class)
            public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
            """);
        sources.put("fx.Pages", """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            public interface Pages extends Machine<Page, PageStatus, PageTransition> {}
            """);
        sources.put("fx.DocConditions", """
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
    private static void putLookups(Map<String, String> sources) {
        sources.put("fx.DocLookups", """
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
    private static final Map<String, String> USAGE = Map.of("use.WatchUsage", """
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
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), new CompilationId("io.github.graphmaquina:test:main"));

        String watch = content(emitted, "fx.DocsPages");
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
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), new CompilationId("io.github.graphmaquina:test:main"));

        String watch = content(emitted, "fx.DocsPages");
        assertTrue(watch.contains(OWNER_ELEMENTS), watch);
        SourceFiles.Compilation compilation = compile(emitted, Map.of("use.LookupUsage", """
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
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), new CompilationId("io.github.graphmaquina:test:main"));

        SourceFiles.Compilation compilation = compile(emitted, Map.of("use.WrongTransition", """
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
        assertTrue(compilation.codes().stream().allMatch(code -> code.startsWith("compiler.err.")),
                () -> String.valueOf(compilation.codes()));
    }

    /**
     * A machine has the vocabulary of each pair it declares, its watch annotations first and its sub-machine
     * annotations after them, and no pair it does not declare has one: here {@code Docs} declares {@code Pages}
     * and {@code Notes}, {@code Pages} declares {@code Docs}, and {@code Notes} declares no peer.
     */
    @Test
    void namesTheAnnotationsOfEveryOrderedPairAMachineDeclaresAndOfNoOther() {
        GenerationModel model = new GenerationModel(List.of(graph("Docs", List.of("fx.Pages", "fx.Notes")),
                graph("Notes", List.of()), graph("Pages", List.of("fx.Docs"))), List.of());

        List<String> pairs = ApiEmitter.annotationTypes(model).stream().map(TypeName::value)
                .filter((String name) -> !name.contains("Graph.")).toList();

        assertEquals(List.of("fx.DocsPages.Watch", "fx.DocsPages.Watches", "fx.DocsPages.When",
                "fx.DocsPages.Submachine", "fx.DocsPages.Submachines", "fx.DocsPages.Exit",
                "fx.DocsNotes.Watch", "fx.DocsNotes.Watches", "fx.DocsNotes.When",
                "fx.DocsNotes.Submachine", "fx.DocsNotes.Submachines", "fx.DocsNotes.Exit",
                "fx.PagesDocs.Watch", "fx.PagesDocs.Watches", "fx.PagesDocs.When",
                "fx.PagesDocs.Submachine", "fx.PagesDocs.Submachines", "fx.PagesDocs.Exit"), pairs);
    }

    @Test
    void reportsAPeerThatIsNotALocalMachineAtTheOwnerOrigin() {
        GraphDescriptor owner = new GraphDescriptor(new TypeName("fx.Docs"), new PackageName("fx"),
                new RenderedType("fx.Doc"), new TypeName("fx.DocStatus"), List.of(new StateName("DRAFT")),
                new TypeName("fx.DocTransition"), List.of(new TransitionName("SUBMIT")),
                List.of(new TypeName("other.Bills")), new SourceLocation(new SourcePath("fx/Docs.java"), 7L, 1L));
        CodegenException failure = assertThrows(CodegenException.class,
                () -> ApiEmitter.emit(new GenerationModel(List.of(owner), List.of()),
                new CompilationId("io.github.graphmaquina:test:main")));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals(new SourcePath("fx/Docs.java"), failure.location().orElseThrow().path());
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
        GraphDescriptor owner = graph("Docs", List.of("other.Bills"));
        GraphDescriptor bills = new GraphDescriptor(new TypeName("other.Bills"), new PackageName("other"),
                new RenderedType("other.Bill"), new TypeName("other.BillStatus"),
                List.of(new StateName("OPEN"), new StateName("PAID")), new TypeName("other.BillTransition"),
                List.of(new TransitionName("PAY")), List.of(),
                new SourceLocation(new SourcePath("src/main/java/other/Bills.java"), 3L, 1L));
        GenerationModel model = new GenerationModel(List.of(owner), List.of());

        List<GeneratedSource> emitted = ApiEmitter.emit(model, List.of(bills),
                new CompilationId("io.github.graphmaquina:test:main"));

        assertEquals(List.of("fx.DocsGraph", "fx.DocsBills"),
                emitted.stream().map(GeneratedSource::qualifiedName).map(TypeName::value)
                .filter((String name) -> !name.startsWith("io.github.graphmaquina.generated.")).toList());
        assertTrue(content(emitted, "fx.DocsBills").contains("other.BillStatus[] allIn() default {};"),
                content(emitted, "fx.DocsBills"));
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

        List<Path> files = write(directory.resolve("generated"), emitted);
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, directory.resolve("classes"));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /** A machine {@code fx.<name>} over enums of its own, declaring {@code peers}. */
    private static GraphDescriptor graph(String name, List<String> peers) {
        return new GraphDescriptor(new TypeName("fx." + name), new PackageName("fx"),
                new RenderedType("fx." + name + "Entity"), new TypeName("fx." + name + "Status"),
                List.of(new StateName("OPEN")), new TypeName("fx." + name + "Transition"),
                List.of(new TransitionName("CLOSE")), peers.stream().map(TypeName::new).toList(),
                new SourceLocation(new SourcePath("fx/" + name + ".java"), 1L, 1L));
    }

    private GenerationModel model() {
        Path sources = directory.resolve("sources");
        SourceFiles.write(sources, ORIGINALS);
        return Bootstrap.inspect(new GenerationRequest(directory, List.of(sources), SourceFiles.classpath(),
                directory.resolve("generated"), directory.resolve("processor-generated"), directory.resolve("classes"),
                directory.resolve("work"), new CompilationId("io.github.graphmaquina:test:main")));
    }

    private SourceFiles.Compilation compile(List<GeneratedSource> emitted, Map<String, String> usage) {
        List<Path> files = new ArrayList<>(SourceFiles.write(directory.resolve("sources"), ORIGINALS));
        files.addAll(SourceFiles.write(directory.resolve("usage"), usage));
        files.addAll(write(directory.resolve("generated"), emitted));
        return SourceFiles.compileStrict(files, directory.resolve("classes"));
    }

    private static List<Path> write(Path root, List<GeneratedSource> emitted) {
        List<Path> written = new ArrayList<>();
        for (GeneratedSource source : emitted) {
            Path file = root.resolve(source.qualifiedName().value().replace('.', '/') + ".java");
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

    private static String content(List<GeneratedSource> emitted, String qualifiedName) {
        return emitted.stream().filter(source -> source.qualifiedName().equals(new TypeName(qualifiedName))).findFirst()
                .orElseThrow().content();
    }
}
