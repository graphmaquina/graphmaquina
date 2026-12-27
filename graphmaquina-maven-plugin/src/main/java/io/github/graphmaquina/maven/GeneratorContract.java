package io.github.graphmaquina.maven;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Everything this plugin repeats of the generator, {@code graphmaquina-codegen}, and of the annotation processor,
 * {@code graphmaquina-processor}. It runs the first as a process and has javac run the second, and loads the classes of
 * neither, so each of these is a copy, which must change together with its owner. Each one names that owner. So do the
 * copies that belong to a set this plugin adds to: the files of the work directory in {@link WorkFile}, the names the
 * walk leaves out in {@link DefaultExclude} and the option of the processor in {@link JoinedJavacOption}.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class GeneratorContract {

    /** The entry point of the generator. Owner: the class {@code io.github.graphmaquina.codegen.CodegenMain}. */
    static final ClassName MAIN_CLASS = new ClassName("io.github.graphmaquina.codegen.CodegenMain");

    /** The package of what the generator emits outside the packages of a project. Owner: {@code GenerationFiles}. */
    static final SourcePath GENERATED_PACKAGE = new SourcePath("io/github/graphmaquina/generated");

    /** The package of the carrier of every compilation. Owner: {@code GenerationFiles}, with dots. */
    static final SourcePath CARRIER_PACKAGE = new SourcePath(GENERATED_PACKAGE + "/bootstrap");

    /** The annotation processor, as a dependency names it. Owner: the build of {@code graphmaquina-processor}. */
    static final Coordinates PROCESSOR = new Coordinates(Coordinates.STATEGRAPH_PLUGIN.group(),
        new Coordinates.ArtifactId("graphmaquina-processor"));

    /** The annotation processor, as a {@code -processor} list names it. Owner: the class of that name. */
    static final ClassName PROCESSOR_CLASS = new ClassName("io.github.graphmaquina.processor.StateGraphProcessor");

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
                + HexFormat.of().formatHex(hash).substring(0, 16) + FileKind.JAVA);
        } catch (NoSuchAlgorithmException absent) {
            throw new IllegalStateException("this Java runtime provides no SHA-256, which every Java runtime must",
                absent);
        }
    }

    /** The operations of the generator this plugin runs, as its command line names them. Owner: {@code CodegenMain}. */
    enum Operation {

        GENERATE,
        PREPARE_COMPILE,
        COMPLETE_COMPILE,
        EXPORT_DOT,
        LIST_EXPORTS;

        /**
         * What follows the main class on the command line of the generator to run this operation over
         * {@code requestFile}. Owner of the name of the option: {@code CodegenMain}.
         */
        List<String> renderArguments(Path requestFile) {
            return List.of(toString(), "--request", requestFile.toString());
        }

        /** The first argument of the command line of this operation. */
        @Override
        public String toString() {
            return Spelling.kebabCase(this).toString();
        }
    }

    /**
     * The members of the requests this plugin writes. Owner: {@code ManifestCodec}, which passes over a member it does
     * not know, so a name that differs from its own counts as absent there.
     */
    enum RequestMember {

        PROJECT_DIRECTORY,
        SOURCES,
        CLASSPATH,
        SOURCES_OUTPUT,
        PROCESSOR_SOURCES_OUTPUT,
        CLASSES_OUTPUT,
        WORK_DIRECTORY,
        COMPILATION_ID,
        RELEASE,
        ENCODING,
        OUTPUT_DIRECTORY;

        /** The name of this member in the JSON document. */
        @Override
        public String toString() {
            return Spelling.camelCase(this).toString();
        }
    }

    /** The indexes of a compilation, in its class output. Owner: {@code GenerationFiles}. */
    @RequiredArgsConstructor
    enum IndexFile {

        /** The index of a completed compilation. */
        PUBLISHED("META-INF/graphmaquina/exports.json"),

        /** The index of a compilation javac has not yet accepted. */
        PENDING("META-INF/graphmaquina/pending-exports.json");

        private final String spelling;

        /** This index in {@code classesOutput}. */
        Path in(Path classesOutput) {
            return classesOutput.resolve(spelling);
        }
    }
}
