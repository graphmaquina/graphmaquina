package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Dependencies put together from pieces that do not belong together, as a hand-made assembly step leaves them: a jar
 * that lost a class its export index describes, or that carries another build's class of the same name, a machine in
 * another jar than its index, a facade compiled against another vocabulary, and a jar of sources. The producer is
 * {@link TypedFixtures#minimal()}.
 */
class MixedArtifactsTest {

    /** A consumer that uses nothing of the producer, whose index is checked all the same. */
    private static final Map<TypeName, String> UNRELATED = Map.of(new TypeName("cons.Hooks"), """
            package cons;
            public final class Hooks {
                @io.github.graphmaquina.annotation.GraphHook public void notified(String value) { }
            }
            """);

    /** A consumer whose set holds the producer's machine. */
    private static final Map<TypeName, String> SHELF = Map.of(new TypeName("cons.Shelf"), """
            package cons;
            import fx.Docs;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            @StateGraphs
            public interface Shelf extends Machines {
                Docs docs();
            }
            """);

    @TempDir
    Path directory;

    @Test
    void refusesAJarThatLostTheHostOfASymbolItsIndexDescribes() throws IOException {
        Path jar = producer();
        PublishedJars.moved(jar, "fx/DocActions.class", directory.resolve("lost.jar"));

        assertRefused(jar, "describes the symbol fx.DocActionsRefs.Publish on the host fx.DocActions, which this"
                + " compilation does not declare");
    }

    @Test
    void refusesAJarWhoseStateEnumIsAnotherBuildsClass() throws IOException {
        Path jar = producer();
        Path other = compiled(Map.of("fx/DocStatus.java", "package fx;\npublic final class DocStatus { }\n"), "");
        replace(jar, "fx/DocStatus.class", other);

        assertRefused(jar, "describes the machine fx.Docs over the state enum fx.DocStatus, which this compilation"
                + " does not declare");
    }

    /**
     * The facade extends a {@code Machine} of two type arguments, so it passes nothing where the transition enum
     * belongs, and that enum, which the jar lost, is a claim that no longer holds rather than a missing dependency.
     */
    @Test
    void refusesAJarWhoseFacadeExtendsAMachineWithoutATransitionEnum() throws IOException {
        Path jar = producer();
        Path other = compiled(Map.of(
                "io/github/graphmaquina/api/Machine.java",
                "package io.github.graphmaquina.api;\npublic interface Machine<E, S extends Enum<S>> { }\n",
                "fx/Doc.java", "package fx;\npublic final class Doc { }\n",
                "fx/DocStatus.java", "package fx;\npublic enum DocStatus { DRAFT, PUBLISHED }\n",
                "fx/Docs.java", "package fx;\npublic interface Docs"
                        + " extends io.github.graphmaquina.api.Machine<Doc, DocStatus> { }\n"), "");
        replace(jar, "fx/Docs.class", other);
        PublishedJars.moved(jar, "fx/DocTransition.class", directory.resolve("lost.jar"));

        assertRefused(jar, "describes the machine fx.Docs over the transition enum fx.DocTransition, which this"
                + " compilation does not declare");
    }

    /** Which jar carries the facade does not matter once an index of the classpath describes the machine. */
    @Test
    void aSetHoldsAMachineWhoseClassIsInAnotherJarThanTheIndexThatDescribesIt() throws IOException {
        Path jar = producer();
        Path facade = PublishedJars.moved(jar, "fx/Docs.class", directory.resolve("facade.jar"));

        Compilation.Result result = Compilation.compileTyped(SHELF, List.of(jar, facade));

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(new TypeName("cons.ShelfRuntime")), result.describe());
    }

    /**
     * javac also reads sources from a jar. A machine read that way was compiled by no producer, so it is reported as
     * the source javac compiled implicitly it is, not as one whose producer forgot to package its export index.
     */
    @Test
    void sg602AMachineReadFromAJarOfSources() throws IOException {
        Compilation.Result result = overAJarOfSources(SHELF);

        // Printing the errors with their positions would read the jar, which javac has closed by now.
        assertEquals(List.of("[" + DiagnosticCode.SG602 + "] cons.Shelf holds fx.Docs, which this compilation never"
                + " processed, so neither gets a companion: javac does not process a source it compiles implicitly,"
                + " from the source path, so pass every source of the compilation to javac"), result.errors());
    }

    /** Nor is a symbol read that way one of a producer that forgot its export index. */
    @Test
    void sg605ASymbolReadFromAJarOfSources() throws IOException {
        Map<TypeName, String> consumer = TypedFixtures.minimal();
        consumer.remove(FxTypes.DOC_ACTIONS);

        assertEquals(List.of("[" + DiagnosticCode.SG605 + "] fx.DocActionsRefs.Publish is not a symbol this"
                + " compilation exports or depends on; use one of the generated <Host>Refs types"),
                overAJarOfSources(consumer).errors());
    }

    /**
     * A facade another build compiled, whose vocabulary took any class where this one takes a symbol of one role or a
     * failure kind: javac reads the values from the class file as they are, so the set that holds the machine refuses
     * each of them.
     */
    @ParameterizedTest
    @MethodSource("foreignValues")
    void refusesAValueTheVocabularyOfAnotherBuildLetThrough(String action, DiagnosticCode code, String why)
            throws IOException {
        Path jar = producer();
        replace(jar, "fx/Docs.class", anotherBuild(Map.of(), (String facade) ->
                facade.replace("DocActionsRefs.Publish.class", action)));

        Compilation.Result result = Compilation.compileTyped(SHELF, List.of(jar));

        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.errors().get(0).startsWith("[" + code + "] " + why), result.describe());
    }

    /** What the other build wrote as the action of the edge, the code that refuses it and how its message starts. */
    static List<Arguments> foreignValues() {
        return List.of(
                Arguments.of("int.class", DiagnosticCode.SG605, "int is not a generated symbol"),
                Arguments.of("DocRefs.Id.class", DiagnosticCode.SG605, "fx.DocRefs.Id exports property, not an action"),
                Arguments.of("DocActionsRefs.Publish.class, recoveries ="
                        + " @DocsGraph.Recovery(kind = int.class, transition = PUBLISH)", DiagnosticCode.SG303,
                        "int is not a failure kind; "));
    }

    /** A facade compiled against a {@code Machine} that asked for no enums names no states this one can use. */
    @Test
    void refusesAFacadeOfAnotherBuildWhoseStatesAreNoEnum() throws IOException {
        Path jar = producer();
        replace(jar, "fx/Docs.class", anotherBuild(Map.of("io/github/graphmaquina/api/Machine.java",
                "package io.github.graphmaquina.api;\npublic interface Machine<E, S, T> { }\n"), (String facade) ->
                facade.replace("Machine<Doc, DocStatus,", "Machine<Doc, String,")));

        Compilation.Result result = Compilation.compileTyped(SHELF, List.of(jar));

        assertEquals(List.of("[" + DiagnosticCode.SG601 + "] Docs does not resolve Machine<E, S, T> to a concrete"
                + " entity type and two distinct enum types for its states and its transition identifiers"),
                result.errors(), result.describe());
    }

    /**
     * The class output of the producer with its facade edited by {@code facade}, a vocabulary whose elements take any
     * class, and {@code library}, sources given by path, in the place of the classes of this library they declare.
     */
    private Path anotherBuild(Map<String, String> library, UnaryOperator<String> facade) throws IOException {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        ManifestEdits.generated(prepared, new TypeName("fx.DocsGraph"), (String source) ->
                source.replaceAll("Class<\\? extends [^>]*>", "Class<?>"));
        ManifestEdits.original(prepared, FxTypes.DOCS, facade);
        Map<String, String> sources = new LinkedHashMap<>(library);
        for (Path root : List.of(prepared.request().sources().get(0), prepared.request().sourcesOutput())) {
            for (Path file : files(root)) {
                sources.put(root.relativize(file).toString(), Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return compiled(sources, System.getProperty("java.class.path"));
    }

    /** The producer, packaged as its build publishes it. */
    private Path producer() throws IOException {
        return PublishedJars.publish(TypedFixtures.minimal(), directory.resolve("producer.jar"),
                UnaryOperator.identity());
    }

    /** Expects a consumer of {@code jar} to be told once that its manifest is refused, for {@code why}. */
    private static void assertRefused(Path jar, String why) {
        Compilation.Prepared prepared = Compilation.prepare(UNRELATED, List.of(jar));

        Compilation.Result result = Compilation.compilePrepared(prepared);

        assertEquals(List.of("[" + DiagnosticCode.SG602 + "] the annotation manifest "
                + prepared.generation().annotationManifest() + " " + why), result.errors(), result.describe());
    }

    /** Compiles {@code consumer} with every source of the producer, generated ones too, in a jar of its source path. */
    private Compilation.Result overAJarOfSources(Map<TypeName, String> consumer) throws IOException {
        Path sources = directory.resolve("sources.jar");
        Compilation.Prepared producer = Compilation.prepare(TypedFixtures.minimal());
        try (FileSystem archive = FileSystems.newFileSystem(sources, Map.of("create", "true"))) {
            copy(producer.request().sources().get(0), archive);
            copy(producer.request().sourcesOutput(), archive);
        }
        return Compilation.compileWithoutLifecycle(Compilation.prepare(consumer),
                List.of("-sourcepath", sources.toString(), "-implicit:class"));
    }

    /** Puts the class file {@code entry} of the class output {@code classes} in the place of the one in {@code jar}. */
    private static void replace(Path jar, String entry, Path classes) throws IOException {
        try (FileSystem archive = FileSystems.newFileSystem(jar)) {
            Files.copy(classes.resolve(entry), archive.getPath(entry), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** The class output of {@code sources}, given by path, compiled over {@code classpath} without any processor. */
    private Path compiled(Map<String, String> sources, String classpath) throws IOException {
        Path root = directory.resolve("other");
        Path classes = Files.createDirectories(root.resolve("classes"));
        List<String> arguments = new ArrayList<>(List.of("-proc:none", "-d", classes.toString(), "-classpath",
                classpath));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = root.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue(), StandardCharsets.UTF_8);
            arguments.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                arguments.toArray(new String[0])));
        return classes;
    }

    /** Copies every source under {@code root} into {@code archive}, at the path it has under {@code root}. */
    private static void copy(Path root, FileSystem archive) throws IOException {
        for (Path file : files(root)) {
            Path entry = archive.getPath("/").resolve(root.relativize(file).toString().replace('\\', '/'));
            Files.createDirectories(entry.getParent());
            Files.copy(file, entry);
        }
    }

    /** Every source under {@code root}. */
    private static List<Path> files(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter((Path file) -> file.toString().endsWith(".java")).sorted().toList();
        }
    }
}
