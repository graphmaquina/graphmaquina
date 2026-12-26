package io.github.graphmaquina.dsl;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.NonNull;

/**
 * The rejection policy of one state, by names: the default reason plus the ones declared per identifier,
 * in the order they were declared. Both producers of an outline establish that order deliberately, so this
 * record keeps it rather than re-copying into an unspecified one.
 */
public record PolicyOutline(@NonNull StateName state, @NonNull String otherwiseReason,
                            @NonNull Map<TransitionName, String> rejectionReasons) {

    public PolicyOutline {
        Map<TransitionName, String> ordered = new LinkedHashMap<>();
        rejectionReasons.forEach((TransitionName transition, String reason) -> ordered.put(
                Objects.requireNonNull(transition, "rejected transition"),
                Objects.requireNonNull(reason, "rejection reason")));
        rejectionReasons = Collections.unmodifiableMap(ordered);
    }

    /** The reason the terminal state {@code state} gives when it declares no policy, from either producer. */
    public static String terminalReason(@NonNull StateName state) {
        return "terminal state " + state + " accepts no transitions";
    }
}
