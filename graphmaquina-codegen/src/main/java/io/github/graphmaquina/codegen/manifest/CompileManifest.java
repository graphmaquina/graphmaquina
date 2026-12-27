package io.github.graphmaquina.codegen.manifest;

import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.TypeName;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.NonNull;

/**
 * The combined manifest for one compilation: the local {@link ExportIndex} being produced, the indexes its
 * classpath publishes, which the annotation processor resolves the compilation against, where the annotation
 * processor's own inventory lives, and the source files this compilation owns (relative to their source root).
 */
public record CompileManifest(int schemaVersion, @NonNull ToolVersion toolVersion,
        @NonNull ExportIndex local, @NonNull List<ExportIndex> dependencies,
        @NonNull Path processorInventory, @NonNull List<RelativePath> ownedSources) {

    public CompileManifest {
        dependencies = List.copyOf(dependencies);
        ownedSources = List.copyOf(ownedSources);
    }

    /** Every index this compilation is resolved against: its own first, then the ones its classpath publishes. */
    public List<ExportIndex> indexes() {
        List<ExportIndex> indexes = new ArrayList<>();
        indexes.add(local);
        indexes.addAll(dependencies);
        return List.copyOf(indexes);
    }

    /**
     * Every generated annotation type of this compilation, the ones it produces and the ones it depends on, in the
     * order of {@link #indexes}.
     */
    public Set<TypeName> annotationTypes() {
        Set<TypeName> types = new LinkedHashSet<>();
        for (ExportIndex index : indexes()) {
            types.addAll(index.annotationTypes());
        }
        return Collections.unmodifiableSet(types);
    }
}
