package io.github.graphmaquina.export;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.NonNull;

/**
 * The rejection policy of one state, by names. It is drawn as an attribute of its node, never as an arrow:
 * a rejection is not an edge.
 *
 * @param state the state that declares it
 * @param otherwiseReason the reason used for any identifier without its own
 * @param rejectionReasons the reasons declared per identifier, in the order given; a null name or reason is refused
 */
public record PolicyView(@NonNull StateName state, @NonNull String otherwiseReason,
                         @NonNull Map<TransitionName, String> rejectionReasons) {

    public PolicyView {
        Map<TransitionName, String> ordered = new LinkedHashMap<>();
        rejectionReasons.forEach((TransitionName transition, String reason) -> ordered.put(
                Objects.requireNonNull(transition, "rejected transition"),
                Objects.requireNonNull(reason, "rejection reason")));
        rejectionReasons = Collections.unmodifiableMap(ordered);
    }
}
