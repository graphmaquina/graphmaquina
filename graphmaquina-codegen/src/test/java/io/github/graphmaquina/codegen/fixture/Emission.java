package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.emit.ApiEmitter;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.source.Bootstrap;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The sources generated for what a test read, without publishing them. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Emission {

    /** The sources of {@code inspection}, ending with the carrier of {@code compilation}. */
    public static List<GeneratedSource> of(Bootstrap.Inspection inspection, CompilationId compilation) {
        return ApiEmitter.emit(inspection.model(), inspection.reasonTypes(), inspection.dependencyPeers(),
                compilation);
    }
}
