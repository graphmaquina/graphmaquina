package io.github.graphmaquina.codegen;

import java.util.Locale;
import java.util.Optional;

/**
 * An operation of {@link CodegenMain}, which prints as the name its command line takes: the constant's in lower case,
 * its words joined by hyphens.
 */
enum Operation {
    GENERATE, PREPARE_COMPILE, COMPLETE_COMPILE, EXPORT_DOT, LIST_EXPORTS;

    /** The operation the command line names {@code spelling}, or empty when no operation has that name. */
    static Optional<Operation> of(String spelling) {
        for (Operation operation : values()) {
            if (operation.toString().equals(spelling)) {
                return Optional.of(operation);
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
