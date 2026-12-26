package io.github.graphmaquina.codegen;

import java.util.Optional;
import lombok.RequiredArgsConstructor;

/** An operation of {@link CodegenMain}, which prints as the name its command line takes. */
@RequiredArgsConstructor
enum Operation {
    GENERATE("generate"),
    PREPARE_COMPILE("prepare-compile"),
    COMPLETE_COMPILE("complete-compile"),
    EXPORT_DOT("export-dot"),
    LIST_EXPORTS("list-exports");

    private final String label;

    /** The operation the command line names {@code spelling}, or empty when no operation has that name. */
    static Optional<Operation> of(String spelling) {
        for (Operation operation : values()) {
            if (operation.label.equals(spelling)) {
                return Optional.of(operation);
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return label;
    }
}
