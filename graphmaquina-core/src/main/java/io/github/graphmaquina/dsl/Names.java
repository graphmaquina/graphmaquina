package io.github.graphmaquina.dsl;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.Subject;
import io.github.graphmaquina.name.CallbackName;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;

/** Resolves the name used in diagnostics and rendering for an action or guard instance. */
final class Names {

    /** The callback of an edge that the refusal of one without a name speaks of. */
    @RequiredArgsConstructor
    enum Callback {
        ACTION("the action"),
        GUARD("a guard");

        private final String description;

        private String describe(Subject owner) {
            return description + " of " + owner;
        }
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
     * The {@code declared} name, or else the one {@code fromLabel} makes of the simple name of the class of
     * {@code instance}; or records SG106 and returns empty when neither gives one.
     */
    static <N extends CallbackName> Optional<N> resolve(Optional<N> declared, Object instance,
                                                        Function<String, N> fromLabel, Callback callback,
                                                        Subject edge, int fromOrdinal, int toOrdinal,
                                                        Problems problems) {
        if (declared.isPresent()) {
            return declared;
        }
        Optional<String> derived = defaultLabel(instance);
        if (derived.isEmpty()) {
            problems.add(DiagnosticCode.SG106, fromOrdinal, toOrdinal,
                    callback.describe(edge)
                            + " is a lambda or anonymous class and has no name: use the named overload");
        }
        return derived.map(fromLabel);
    }
}
