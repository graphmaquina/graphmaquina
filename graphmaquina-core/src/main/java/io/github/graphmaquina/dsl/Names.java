package io.github.graphmaquina.dsl;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.name.CallbackName;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;

/** Resolves the name used in diagnostics and rendering for an action or guard instance. */
final class Names {

    /** The callback of an edge that a refusal of its name speaks of. */
    @RequiredArgsConstructor
    enum Callback {
        ACTION("the action"),
        GUARD("a guard");

        private final String description;
    }

    private Names() { }

    /** Simple class name, except for lambdas, method references and anonymous classes. */
    private static Optional<String> defaultLabel(Object instance) {
        Class<?> type = instance.getClass();
        if (type.isSynthetic() || type.isHidden() || type.isAnonymousClass() || type.getSimpleName().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(type.getSimpleName());
    }

    /**
     * The name, which {@code fromLabel} makes of the declared {@code label} or else of the simple name of the class of
     * {@code instance}; or records SG106/SG107 and returns empty. The label is checked before the name is made, so a
     * blank one is a problem of the graph like any other instead of the refusal of {@code fromLabel}.
     */
    static <N extends CallbackName> Optional<N> resolve(Optional<String> label, Object instance,
                                                        Function<String, N> fromLabel, Callback callback,
                                                        String edgeText, int fromOrdinal, int toOrdinal,
                                                        Problems problems) {
        if (label.isPresent()) {
            if (label.get().isBlank()) {
                problems.add(DiagnosticCode.SG107, fromOrdinal, toOrdinal,
                        callback.description + " of " + edgeText + DiagnosticMessages.BLANK_NAME_SUFFIX);
                return Optional.empty();
            }
            return label.map(fromLabel);
        }
        Optional<String> derived = defaultLabel(instance);
        if (derived.isEmpty()) {
            problems.add(DiagnosticCode.SG106, fromOrdinal, toOrdinal,
                    callback.description + " of " + edgeText
                            + " is a lambda or anonymous class and has no name: use the named overload");
        }
        return derived.map(fromLabel);
    }
}
