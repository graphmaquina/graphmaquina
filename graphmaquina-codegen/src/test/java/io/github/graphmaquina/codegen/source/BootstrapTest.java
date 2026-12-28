package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.GenerateGraphApi;
import io.github.graphmaquina.annotation.StateGraphs;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.OtherPackages;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies what the one walk of the original sources exposes besides the model: every file it read, the path that
 * file stands at below its source root, and the top-level types it declares. That is what the publication checks
 * a generated type against, so it must reach every source the build compiles, the ones behind symbolic links
 * included, exactly as the walk that produced the model reached them.
 */
class BootstrapTest {

    private static final String HELPERS = FxSources.HELPERS_DECLARING_DOC_REFS;
    private static final TypeName ALPHA = new TypeName("fx.Alpha");
    private static final TypeName BETA = new TypeName("fx.Beta");

    @TempDir
    Path project;

    /** {@link #HELPERS} as the walk exposes it from the source root {@code root}, which is {@code src}. */
    private static Bootstrap.OriginalSource helpersUnder(Path root) {
        return new Bootstrap.OriginalSource(SourceFiles.source(root, Fx.HELPERS),
                new SourcePath("src/fx/Helpers.java"), new RelativePath("fx/Helpers.java"),
                List.of(Fx.HELPERS, Fx.DOC_REFS));
    }

    /** A file of a source directory stands at its path below that directory; only its top-level types count. */
    @Test
    void exposesEverySourceItReadWithItsPathAndItsTopLevelTypes() {
        Path root = Folder.SRC.in(project);
        SourceFiles.write(root, Map.of(Fx.HELPERS, HELPERS,
                Fx.ORDER, "package fx;\npublic class Order {\n    static final class Line {}\n}\n"));

        List<Bootstrap.OriginalSource> sources = Bootstrap.read(request(List.of(root))).sources();

        assertEquals(List.of(helpersUnder(root),
                new Bootstrap.OriginalSource(root.resolve("fx/Order.java"), new SourcePath("src/fx/Order.java"),
                new RelativePath("fx/Order.java"), List.of(Fx.ORDER))), sources);
    }

    /** A source root that is itself a link is walked through, as javac reads the files behind it. */
    @Test
    void exposesTheDeclarationsUnderASourceRootThatIsASymbolicLink() throws IOException {
        Path shared = Folder.SHARED.in(project);
        SourceFiles.write(shared, Map.of(Fx.HELPERS, HELPERS));
        Path root = SymbolicLinks.create(Folder.SRC.in(project), shared);

        List<Bootstrap.OriginalSource> sources = Bootstrap.read(request(List.of(root))).sources();

        assertEquals(List.of(helpersUnder(root)), sources);
    }

    /** A package directory that is a link inside a real source root is walked through as well. */
    @Test
    void exposesTheDeclarationsInAPackageDirectoryThatIsASymbolicLink() throws IOException {
        Path shared = Folder.SHARED.in(project);
        SourceFiles.write(shared, Map.of(Fx.HELPERS, HELPERS));
        Path root = Files.createDirectories(Folder.SRC.in(project));
        SymbolicLinks.create(root.resolve(Fx.DIRECTORY), shared.resolve(Fx.DIRECTORY));

        List<Bootstrap.OriginalSource> sources = Bootstrap.read(request(List.of(root))).sources();

        assertEquals(List.of(helpersUnder(root)), sources);
    }

    /**
     * A link back to a directory that contains it has no end to walk. The walk skips it, as Gradle skips it, and
     * still exposes every declaration it reached on its way.
     */
    @Test
    void skipsASymbolicLinkThatLeadsBackToADirectoryContainingIt() throws IOException {
        Path root = Folder.SRC.in(project);
        SourceFiles.write(root, Map.of(Fx.HELPERS, HELPERS));
        SymbolicLinks.createLoop(root);

        List<Bootstrap.OriginalSource> sources = Bootstrap.read(request(List.of(root))).sources();

        assertEquals(List.of(helpersUnder(root)), sources);
    }

    /**
     * A file the request names itself has no source root the request names, so it stands where its package
     * declaration puts it: below a root, in the directories of its package, under its own file name. That is where
     * javac and every build look for it, whatever directory it lies in.
     */
    @Test
    void placesAListedSourceWhereItsPackageDeclarationPutsIt() throws IOException {
        Path legacy = SourceFiles.write(Folder.SRC.in(project), Map.of(
                OtherPackages.LEGACY_DOCS_GRAPH, FxSources.LEGACY_DOCS_GRAPH)).get(0);
        Path misplaced = SourceFiles.write(Folder.SRC.in(project), Map.of(new TypeName("weird.Odd"),
                "package fx;\nfinal class Odd {}\n")).get(0);
        Path loose = Files.writeString(Files.createDirectories(project.resolve("loose")).resolve("Loose.java"),
                "final class Loose {}\n", StandardCharsets.UTF_8);

        List<Bootstrap.OriginalSource> sources = Bootstrap.read(request(List.of(legacy, misplaced, loose))).sources();

        assertEquals(List.of(new RelativePath("legacy/fx/DocsGraph.java"), new RelativePath("fx/Odd.java"),
                new RelativePath("Loose.java")), sources.stream().map(Bootstrap.OriginalSource::path).toList());
        assertEquals(List.of(List.of(OtherPackages.LEGACY_DOCS_GRAPH), List.of(new TypeName("fx.Odd")),
                List.of(new TypeName("Loose"))), sources.stream().map(Bootstrap.OriginalSource::types).toList());
    }

    /** The sources are read in the order the request names them, the files of each directory in sorted order. */
    @Test
    void readsTheSourcesInTheOrderTheRequestNamesThemEachDirectorySorted() {
        Path first = project.resolve("first");
        Path second = project.resolve("second");
        SourceFiles.write(first, Map.of(new TypeName("zz.Last"), "package zz;\nfinal class Last {}\n",
                new TypeName("aa.First"), "package aa;\nfinal class First {}\n"));
        SourceFiles.write(second, Map.of(new TypeName("bb.Middle"), "package bb;\nfinal class Middle {}\n"));

        List<Bootstrap.OriginalSource> sources = Bootstrap.read(request(List.of(second, first))).sources();

        assertEquals(List.of(new SourcePath("second/bb/Middle.java"), new SourcePath("first/aa/First.java"),
                new SourcePath("first/zz/Last.java")), sources.stream().map(Bootstrap.OriginalSource::origin).toList());
    }

    /**
     * A machine and a set are top-level interfaces, which the processor demands of a member interface with
     * {@code SG502}. It never sees a local one, so the walk refuses a local interface marked as either, which would
     * otherwise generate nothing without a word.
     */
    @Test
    void refusesAMachineOrASetDeclaredAsALocalInterface() {
        Map<Class<? extends Annotation>, String> declarations = Map.of(
                GenerateGraphApi.class,
                "@GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)"
                        + " interface Notes extends Machine<Object, State, Id> {}",
                StateGraphs.class, "@StateGraphs interface Shelf extends Machines {}");
        for (Map.Entry<Class<? extends Annotation>, String> declaration : declarations.entrySet()) {
            String marker = declaration.getKey().getSimpleName();
            Path root = project.resolve(marker);
            SourceFiles.write(root, Map.of(Fx.HOLDER, """
                    package fx;
                    import io.github.graphmaquina.annotation.*;
                    import io.github.graphmaquina.api.*;
                    public final class Holder {
                        enum State { OPEN }
                        enum Id { CLOSE }
                        static void declare() {
                            %s
                        }
                    }
                    """.formatted(declaration.getValue())));

            CodegenException failure = assertThrows(CodegenException.class,
                    () -> Bootstrap.read(request(List.of(root))));

            assertEquals(DiagnosticCode.SG502, failure.code());
            assertEquals("the marker @" + marker + " is written on a local or anonymous class of"
                    + " fx.Holder, but a machine or a set must be a top-level interface: the generated companion lives"
                    + " next to it in the package", failure.getMessage());
            assertEquals(8L, failure.location().orElseThrow().line());
        }
    }

    /**
     * In the body of a local or anonymous class, javac reads a name as a member type of that class first, declared
     * or inherited from a supertype it spells. A local interface marked with an annotation that such a member type
     * names is no machine and no set, however the file's imports read that name, so the walk refuses nothing.
     */
    @Test
    void acceptsALocalInterfaceMarkedWithAMemberTypeNamedLikeAMachineMarker() {
        Map<Class<? extends Annotation>, String> declarations = Map.of(
                GenerateGraphApi.class, """
                    Object notes = new Lib() {
                        @GenerateGraphApi interface Notes {}
                    };
                    """,
                StateGraphs.class, """
                    class Local extends Lib {
                        @StateGraphs interface Shelf {}
                    }
                    """);
        for (Map.Entry<Class<? extends Annotation>, String> declaration : declarations.entrySet()) {
            String marker = declaration.getKey().getSimpleName();
            Path root = project.resolve(marker);
            List<Path> files = SourceFiles.write(root, Map.of(
                    Fx.LIB, """
                    package fx;
                    public class Lib {
                        public @interface GenerateGraphApi {}
                        public @interface StateGraphs {}
                    }
                    """,
                    Fx.HOLDER, """
                    package fx;
                    import io.github.graphmaquina.annotation.*;
                    public final class Holder {
                        static void declare() {
                            %s
                        }
                    }
                    """.formatted(declaration.getValue())));
            SourceFiles.Compilation compilation =
                    SourceFiles.compileStrict(files, project.resolve("classes-" + marker));
            assertTrue(compilation.success(), marker + ": " + compilation.messages());

            assertEquals(List.of(), Bootstrap.read(request(List.of(root))).model().graphs(), marker);
        }
    }

    /**
     * The order of the source directories decides neither the order of the machines a manifest lists nor which of two
     * refusals is reported: both follow the canonical names, so a build reads the same on every host.
     */
    @Test
    void ordersMachinesAndRefusalsByCanonicalNameWhateverTheSourceDirectories() {
        Map<TypeName, String> machines = Map.of(ALPHA, machine(ALPHA), BETA, machine(BETA));
        List<Path> reversed = new ArrayList<>();
        for (TypeName name : List.of(BETA, ALPHA)) {
            Path root = project.resolve("machines-" + name);
            SourceFiles.write(root, Map.of(name, machines.get(name)));
            reversed.add(root);
        }
        assertEquals(List.of(ALPHA, BETA),
                Bootstrap.read(request(reversed)).model().graphs().stream().map(GraphDescriptor::facade).toList());

        List<Path> refused = new ArrayList<>();
        for (TypeName name : List.of(new TypeName("fx.Second"), new TypeName("fx.First"))) {
            Path root = project.resolve("refused-" + name);
            SourceFiles.write(root, Map.of(name, """
                    package fx;
                    import io.github.graphmaquina.annotation.StateGraphs;
                    class %s {
                        static void declare() {
                            @StateGraphs interface Shelf {}
                        }
                    }
                    """.formatted(name.simpleName())));
            refused.add(root);
        }
        CodegenException failure =
                assertThrows(CodegenException.class, () -> Bootstrap.read(request(refused)));
        assertEquals(DiagnosticCode.SG502, failure.code());
        assertTrue(failure.getMessage().contains(" class of fx.First, "), failure::getMessage);
    }

    /** The source of the machine {@code type}, of the package {@code fx}, over types of the JDK. */
    private static String machine(TypeName type) {
        return """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
            public interface %s extends Machine<Object, Thread.State, java.time.DayOfWeek> {}
            """.formatted(type.simpleName());
    }

    /** A request over {@code sources} whose outputs share nothing with them. */
    private GenerationRequest request(List<Path> sources) {
        return Requests.of(project, sources, SourceFiles.classpath(), Fx.COMPILATION);
    }
}
