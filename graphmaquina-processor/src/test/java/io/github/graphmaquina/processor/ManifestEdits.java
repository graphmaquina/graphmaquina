package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.TypeName;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.UnaryOperator;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Edits what the generator left for javac, between the two stages of a build: the manifest, a source the generator
 * wrote, or an original it had read. Each edit leaves the rest of the preparation as it was.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class ManifestEdits {

    /** Rewrites the manifest of {@code prepared}. */
    static void manifest(Compilation.Prepared prepared, UnaryOperator<CompileManifest> edit) {
        Path file = prepared.generation().annotationManifest();
        try {
            ManifestCodec.writeCompile(file, edit.apply(ManifestCodec.readCompile(file)));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** Rewrites the index of the compilation itself, the one its manifest carries as the local one. */
    static void local(Compilation.Prepared prepared, UnaryOperator<ExportIndex> edit) {
        manifest(prepared, (CompileManifest manifest) -> new CompileManifest(manifest.schemaVersion(),
                manifest.toolVersion(), edit.apply(manifest.local()), manifest.dependencies(),
                manifest.processorInventory(), manifest.ownedSources()));
    }

    /**
     * Makes what {@code dependency} turns the local index into the only index the manifest carries for the classpath.
     */
    static void dependency(Compilation.Prepared prepared, UnaryOperator<ExportIndex> dependency) {
        manifest(prepared, (CompileManifest manifest) -> new CompileManifest(manifest.schemaVersion(),
                manifest.toolVersion(), manifest.local(), List.of(dependency.apply(manifest.local())),
                manifest.processorInventory(), manifest.ownedSources()));
    }

    /** {@code index} describing {@code graphs} and {@code symbols}, and listing {@code annotationTypes}. */
    static ExportIndex index(ExportIndex index, List<GraphDescriptor> graphs, List<SymbolDescriptor> symbols,
            List<TypeName> annotationTypes) {
        return new ExportIndex(index.schemaVersion(), index.toolVersion(), index.compilationId(),
                new GenerationModel(graphs, symbols), annotationTypes);
    }

    /** Rewrites what the local index says of the symbol {@code qualifiedName}. */
    static void symbol(Compilation.Prepared prepared, String qualifiedName, UnaryOperator<SymbolDescriptor> edit) {
        local(prepared, (ExportIndex index) -> index(index, index.model().graphs(),
                index.model().symbols().stream().map((SymbolDescriptor symbol) ->
                symbol.qualifiedName().equals(new TypeName(qualifiedName)) ? edit.apply(symbol) : symbol).toList(),
                index.annotationTypes()));
    }

    /** Rewrites the original source of {@code qualifiedName}, which the generator has already read. */
    static void original(Compilation.Prepared prepared, String qualifiedName, UnaryOperator<String> edit) {
        rewrite(prepared.request().sources().get(0), qualifiedName, edit);
    }

    /** Rewrites the source of {@code qualifiedName} that the generator wrote. */
    static void generated(Compilation.Prepared prepared, String qualifiedName, UnaryOperator<String> edit) {
        rewrite(prepared.request().sourcesOutput(), qualifiedName, edit);
    }

    private static void rewrite(Path root, String qualifiedName, UnaryOperator<String> edit) {
        Path file = root.resolve(qualifiedName.replace('.', '/') + ".java");
        try {
            String before = Files.readString(file, StandardCharsets.UTF_8);
            String after = edit.apply(before);
            if (after.equals(before)) {
                throw new IllegalArgumentException("the edit leaves " + qualifiedName + " as it was");
            }
            Files.writeString(file, after, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
