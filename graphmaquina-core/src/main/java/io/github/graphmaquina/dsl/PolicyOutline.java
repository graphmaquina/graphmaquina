package io.github.graphmaquina.dsl;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import lombok.NonNull;

/**
 * The rejection policy of one state, by names: the state and the identifiers it rejects with a reason of their own, in
 * the order of the given set, which both producers make the order of declaration: {@code Set.copyOf} would replace it
 * by one that changes per JVM, and {@link MachineOutline} names the first unknown one. It holds no reason: the checks
 * of an outline read none.
 */
public record PolicyOutline(@NonNull StateName state, @NonNull Set<TransitionName> rejected) {

    public PolicyOutline {
        Set<TransitionName> ordered = new LinkedHashSet<>();
        for (TransitionName transition : rejected) {
            ordered.add(Objects.requireNonNull(transition, "rejected identifier"));
        }
        rejected = Collections.unmodifiableSet(ordered);
    }
}
