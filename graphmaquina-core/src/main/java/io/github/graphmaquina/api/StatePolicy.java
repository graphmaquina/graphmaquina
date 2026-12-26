package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.internal.Reasons;
import io.github.graphmaquina.name.StateName;
import java.util.List;
import java.util.Map;
import lombok.NonNull;

/**
 * Rejection policy of one state: the reason given when a requested transition has no edge from it, plus the
 * reasons declared for specific identifiers. It is not an edge and never becomes one. No reason may be blank,
 * the default one or one declared for an identifier.
 *
 * @param <S> state enum
 * @param <T> transition identifier enum
 * @param state the state this policy describes
 * @param otherwiseReason the reason used for any identifier without its own
 * @param rejectionReasons reasons declared for specific identifiers, in the iteration order of the given map, which
 *     for the DSL is the order they were declared
 */
public record StatePolicy<S extends Enum<S>, T extends Enum<T>>(@NonNull S state,
                                                                @NonNull String otherwiseReason,
                                                                @NonNull Map<T, String> rejectionReasons) {

    public StatePolicy {
        rejectionReasons = Reasons.orderedReasons(rejectionReasons);
        if (otherwiseReason.isBlank() || Reasons.anyBlank(rejectionReasons.values())) {
            throw new IllegalArgumentException(DiagnosticMessages.describeBlankPolicy(List.of(StateName.of(state))));
        }
    }

    /** The reason a request for {@code transition}, which has no edge from the state, is rejected with. */
    public String reasonFor(@NonNull T transition) {
        return rejectionReasons.getOrDefault(transition, otherwiseReason);
    }
}
