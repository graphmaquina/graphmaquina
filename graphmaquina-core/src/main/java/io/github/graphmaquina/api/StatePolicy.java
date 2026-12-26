package io.github.graphmaquina.api;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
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
        // Declared order, kept: this map is rendered into a node tooltip, and Map.copyOf iterates in an
        // unspecified order that is salted per JVM, so the same graph would export differently between runs.
        Map<T, String> ordered = new LinkedHashMap<>();
        rejectionReasons.forEach((T transition, String reason) -> ordered.put(
                Objects.requireNonNull(transition, "rejected transition"),
                Objects.requireNonNull(reason, "rejection reason")));
        rejectionReasons = Collections.unmodifiableMap(ordered);
        if (otherwiseReason.isBlank() || anyBlank(ordered.values())) {
            throw new IllegalArgumentException("the policy of " + state.name() + " has a blank reason");
        }
    }

    private static boolean anyBlank(Collection<String> reasons) {
        for (String reason : reasons) {
            if (reason.isBlank()) {
                return true;
            }
        }
        return false;
    }

    /** The reason a request for {@code transition}, which has no edge from the state, is rejected with. */
    public String reason(@NonNull T transition) {
        return rejectionReasons.getOrDefault(transition, otherwiseReason);
    }
}
