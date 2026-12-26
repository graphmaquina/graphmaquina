package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Everything this plugin repeats of the generator, {@code graphmaquina-codegen}, and of the annotation processor,
 * {@code graphmaquina-processor}. It runs the first as a process and has javac run the second, and loads the classes of
 * neither, so each of these is a copy, which must change together with its owner. Each one names that owner.
 */
final class GeneratorContract {

    /** The entry point of the generator. Owner: the class {@code io.github.graphmaquina.codegen.CodegenMain}. */
    static final ClassName MAIN_CLASS = new ClassName("io.github.graphmaquina.codegen.CodegenMain");

    /** The option before the request file on the command line. Owner: {@code CodegenMain}. */
    static final String REQUEST_ARGUMENT = "--request";

    /** The index of a completed compilation, in its class output. Owner: {@code GenerationFiles}. */
    static final Path PUBLISHED_INDEX = Path.of("META-INF/graphmaquina/exports.json");

    /** The index of a compilation javac has not yet accepted, in its class output. Owner: {@code GenerationFiles}. */
    static final Path PENDING_INDEX = Path.of("META-INF/graphmaquina/pending-exports.json");

    /** The manifest of a compilation, in its work directory. Owner: {@code GenerationFiles}. */
    static final Path MANIFEST = Path.of("annotation-manifest.json");

    /**
     * The inventory the preparation of a cycle writes before it retires the first output of the previous one, in the
     * work directory. Owner: {@code GenerationFiles}.
     */
    static final Path PENDING_INVENTORY = Path.of("owned-outputs.pending.json");

    /** The package of what the generator emits outside the packages of a project. Owner: {@code GenerationFiles}. */
    static final SourcePath GENERATED_PACKAGE = new SourcePath("io/github/graphmaquina/generated");

    /** The package of the carrier of every compilation. Owner: {@code GenerationFiles}, with dots. */
    static final SourcePath CARRIER_PACKAGE = new SourcePath(GENERATED_PACKAGE + "/bootstrap");

    /**
     * The names the default excludes of Ant 1.10 name outright, which the generator's walk of a whole root leaves out
     * beside the names {@code ._*}, {@code *~}, {@code #*#}, {@code .#*} and {@code %*%}: the files and directories of
     * version control systems, and the {@code .DS_Store} of macOS. Owner:
     * {@code io.github.graphmaquina.codegen.source.Bootstrap}.
     */
    private static final Set<PathName> WALK_EXCLUDED_NAMES = Stream.of("CVS", ".cvsignore", "SCCS", "vssver.scc",
        ".svn", ".git", ".gitattributes", ".gitignore", ".gitmodules", ".hg", ".hgignore", ".hgsub", ".hgsubstate",
        ".hgtags", ".bzr", ".bzrignore", ".DS_Store").map(PathName::new).collect(Collectors.toUnmodifiableSet());

    /** The annotation processor, as a dependency names it. Owner: the build of {@code graphmaquina-processor}. */
    static final Coordinates PROCESSOR = new Coordinates(Coordinates.STATEGRAPH_PLUGIN.group(),
        new Coordinates.ArtifactId("graphmaquina-processor"));

    /** The annotation processor, as a {@code -processor} list names it. Owner: the class of that name. */
    static final ClassName PROCESSOR_CLASS = new ClassName("io.github.graphmaquina.processor.StateGraphProcessor");

    /**
     * What the compiler argument that names the manifest starts with. Owner: {@code ManifestRegistry} of the
     * annotation processor, which names the option between the {@code -A} and the {@code =} of javac.
     */
    static final String MANIFEST_ARGUMENT_PREFIX = "-Agraphmaquina.annotationManifest=";

    private GeneratorContract() {
    }

    /**
     * The source of the carrier of {@code compilation}: {@code GraphCompilation} and the first sixteen hexadecimal
     * digits of the SHA-256 of the UTF-8 bytes of its identity. Owner:
     * {@code io.github.graphmaquina.codegen.emit.CompilationMarkerEmitter}.
     */
    static SourcePath carrier(CompilationId compilation) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(compilation.value().getBytes(StandardCharsets.UTF_8));
            return new SourcePath(CARRIER_PACKAGE + "/GraphCompilation"
                + HexFormat.of().formatHex(hash).substring(0, 16) + SourcePath.JAVA_SUFFIX);
        } catch (NoSuchAlgorithmException absent) {
            throw new IllegalStateException("this Java runtime provides no SHA-256, which every Java runtime must",
                absent);
        }
    }

    /**
     * Whether the generator's walk of a whole root leaves out a directory named {@code directory}, with everything
     * inside it: whether a default exclude of Ant names it, as {@code ._*}, {@code *~}, {@code #*#}, {@code .#*},
     * {@code %*%} or one of {@link #WALK_EXCLUDED_NAMES}. Owner:
     * {@code io.github.graphmaquina.codegen.source.Bootstrap}.
     */
    static boolean walkExcludes(PathName directory) {
        String name = directory.value();
        return name.startsWith("._")
            || WALK_EXCLUDED_NAMES.contains(directory)
            || name.endsWith("~")
            || (name.length() > 1 && name.startsWith("#") && name.endsWith("#"))
            || name.startsWith(".#")
            || (name.length() > 1 && name.startsWith("%") && name.endsWith("%"));
    }

    /** The operations of the generator this plugin runs, as its command line names them. Owner: {@code CodegenMain}. */
    @RequiredArgsConstructor
    enum Operation {

        GENERATE("generate"),
        PREPARE_COMPILE("prepare-compile"),
        COMPLETE_COMPILE("complete-compile"),
        EXPORT_DOT("export-dot"),
        LIST_EXPORTS("list-exports");

        private final String spelling;

        /** The first argument of the command line of this operation. */
        @Override
        public String toString() {
            return spelling;
        }
    }

    /**
     * The members of the requests this plugin writes. Owner: {@code ManifestCodec}, which passes over a member it does
     * not know, so a name that differs from its own counts as absent there.
     */
    @RequiredArgsConstructor
    enum RequestMember {

        PROJECT_DIRECTORY("projectDirectory"),
        SOURCES("sources"),
        CLASSPATH("classpath"),
        SOURCES_OUTPUT("sourcesOutput"),
        PROCESSOR_SOURCES_OUTPUT("processorSourcesOutput"),
        CLASSES_OUTPUT("classesOutput"),
        WORK_DIRECTORY("workDirectory"),
        COMPILATION_ID("compilationId"),
        RELEASE("release"),
        ENCODING("encoding"),
        OUTPUT_DIRECTORY("outputDirectory");

        private final String spelling;

        /** The name of this member in the JSON document. */
        @Override
        public String toString() {
            return spelling;
        }
    }
}
