package io.github.graphmaquina.dsl;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.Set;
import lombok.NonNull;

/**
 * The rejection policy of one state, by names: the state and the identifiers it rejects with a reason of their own. It
 * holds no reason: the checks of an outline read none.
 */
public record PolicyOutline(@NonNull StateName state, @NonNull Set<TransitionName> rejected) {

    public PolicyOutline {
        rejected = Set.copyOf(rejected);
    }
}
