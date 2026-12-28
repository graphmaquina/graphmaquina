package io.github.graphmaquina.codegen;

import io.github.graphmaquina.codegen.emit.ApiEmitter;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.DependencyExports;
import io.github.graphmaquina.codegen.manifest.ManifestAssembler;
import io.github.graphmaquina.codegen.manifest.PublishedIndex;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.output.GenerationOutput;
import io.github.graphmaquina.codegen.source.Bootstrap;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.NonNull;

/**
 * The entry point of the generator: reads one request's original sources, emits the typed graph API they declare
 * and publishes it together with the manifest of the compilation that follows.
 *
 * <p>Nothing here compiles or loads the application. The sources are only parsed, the vocabulary is emitted from
 * what their declarations say, and javac verifies the result afterwards, when the annotation processor runs.</p>
 */
public final class StateGraphCodegen {

    private StateGraphCodegen() {
    }

    /**
     * Generates the typed graph API of {@code request} and returns the sources it wrote and its manifest.
     *
     * <p>The dependencies are the indexes the classpath publishes, except the one in this compilation's own class
     * output: a caller may put that output on the classpath as its previous run left it, and its index describes
     * this compilation, never a dependency of it. They are read and checked first, so a fault of a dependency index
     * is reported before any fault of the request's own sources; the declared peers this compilation does not
     * generate are then resolved against them, and the vocabulary is emitted. The original sources are walked and
     * parsed once: the publication checks the generated types against the very sources the model was read from.</p>
     *
     * @throws CodegenException if the request's sources, its classpath indexes or its outputs are not usable, an
     *     original source that javac cannot read or parse included
     * @throws java.io.UncheckedIOException if a source directory cannot be walked, or a file manager javac reads
     *     with cannot be opened or closed
     * @throws IOException if a classpath entry, a manifest or a generated source cannot be read or written, or an
     *     original source or the class output the collision checks look up cannot be examined
     */
    public static GenerationResult generate(@NonNull GenerationRequest request) throws IOException {
        Bootstrap.Inspection inspection =
            Bootstrap.read(request, DependencyExports.read(dependencyClasspath(request)));
        GenerationModel model = inspection.model();
        List<GeneratedSource> sources = ApiEmitter.emit(model, inspection.reasonTypes(),
            inspection.dependencyPeers(), request.compilationId());
        CompileManifest manifest = ManifestAssembler.assemble(request, model, inspection.dependencyPeers(), sources,
            inspection.dependencies().stream().map(PublishedIndex::index).toList());
        return GenerationOutput.publish(request, sources, manifest, inspection.sources());
    }

    /** The classpath of {@code request} without its own class output, compared as absolute, normalized paths. */
    private static List<Path> dependencyClasspath(GenerationRequest request) {
        Path classes = request.classesOutput().toAbsolutePath().normalize();
        List<Path> entries = new ArrayList<>();
        for (Path entry : request.classpath()) {
            if (!entry.toAbsolutePath().normalize().equals(classes)) {
                entries.add(entry);
            }
        }
        return entries;
    }
}
