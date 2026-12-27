package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.internal.Reasons;
import io.github.graphmaquina.name.StateName;
import java.util.List;
import java.util.Map;
import lombok.NonNull;

/**
 * Rejection policy of one state: the reason given when a requested transition has no edge from it, plus the
 * reasons declared for specific identifiers. It is not an edge and never becomes one. Every reason, the default one
 * and those declared for an identifier, is an enum constant or one of the library's own, and its text is neither null
 * nor blank: the constructor refuses any other with {@link IllegalArgumentException}, and what {@code text()} throws
 * propagates.
 *
 * @param <S> state enum
 * @param <T> transition identifier enum
 * @param state the state this policy describes
 * @param otherwise the reason used for any identifier without its own
 * @param rejectionReasons reasons declared for specific identifiers, in the iteration order of the given map, which
 *     for the DSL is the order they were declared
 */
public record StatePolicy<S extends Enum<S>, T extends Enum<T>>(@NonNull S state,
                                                                @NonNull RejectionReason otherwise,
                                                                @NonNull Map<T, RejectionReason> rejectionReasons) {

    public StatePolicy {
        rejectionReasons = Reasons.orderedReasons(rejectionReasons);
        requireGiven(otherwise);
        rejectionReasons.values().forEach(StatePolicy::requireGiven);
        if (Reasons.isBlank(otherwise) || rejectionReasons.values().stream().anyMatch(Reasons::isBlank)) {
            throw new IllegalArgumentException(DiagnosticMessages.describeBlankPolicy(List.of(StateName.of(state))));
        }
    }

    /** The reason a request for {@code transition}, which has no edge from the state, is rejected with. */
    public RejectionReason reasonFor(@NonNull T transition) {
        return rejectionReasons.getOrDefault(transition, otherwise);
    }

    private static void requireGiven(RejectionReason reason) {
        if (!(reason instanceof Enum<?>) && !(reason instanceof EngineReason)) {
            throw new IllegalArgumentException("a policy gives an enum constant as its reason, not a "
                    + reason.getClass().getName());
        }
    }
}
