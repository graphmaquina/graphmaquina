package io.github.graphmaquina.codegen.manifest;

import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.emit.ApiEmitter;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.name.RelativePath;
import java.nio.file.Path;
import java.util.List;
import lombok.NonNull;

/**
 * Assembles the manifest of one compilation: the index this run produces, the indexes its classpath publishes,
 * where the annotation processor writes its own inventory and which source files this generation owns.
 *
 * <p>The local index is what this compilation will publish once javac has verified it, so it carries the model
 * and the canonical names of every generated annotation, the pair vocabularies over the peers the dependencies
 * describe included. The paths of the manifest are the ones the build needs
 * to execute: {@code processorInventory} is the absolute path of the file the processor writes, while
 * {@code ownedSources} are relative to the generated source root, since only that root's contents are owned.</p>
 */
public final class ManifestAssembler {

    private static final RelativePath PROCESSOR_INVENTORY = new RelativePath("processor-inventory.json");

    private ManifestAssembler() {
    }

    /**
     * The manifest of {@code request}, describing {@code model}, whose machines may declare peers of
     * {@code dependencyPeers}, {@code sources} and {@code dependencies}.
     */
    public static CompileManifest assemble(@NonNull GenerationRequest request, @NonNull GenerationModel model,
            @NonNull List<GraphDescriptor> dependencyPeers, @NonNull List<GeneratedSource> sources,
            @NonNull List<ExportIndex> dependencies) {
        ToolVersion toolVersion = ToolVersion.current();
        ExportIndex local = new ExportIndex(GenerationFiles.SCHEMA_VERSION, toolVersion, request.compilationId(), model,
            ApiEmitter.annotationTypes(model, dependencyPeers));
        Path processorInventory = PROCESSOR_INVENTORY.under(request.workDirectory()).toAbsolutePath();
        return new CompileManifest(GenerationFiles.SCHEMA_VERSION, toolVersion, local, dependencies, processorInventory,
            ownedSources(sources));
    }

    /** The generated files, relative to the generated source root and always written with forward slashes. */
    private static List<RelativePath> ownedSources(List<GeneratedSource> sources) {
        return sources.stream()
                .map(source -> source.qualifiedName().sourceFile())
                .sorted()
                .toList();
    }
}
