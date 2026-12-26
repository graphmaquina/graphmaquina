package io.github.graphmaquina.dsl;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import lombok.NonNull;

/**
 * One exit of a {@link SubmachineOutline}, by names.
 *
 * @param terminal the state of the child the exit is declared on
 * @param transition the identifier of the parent it maps to
 */
public record ExitOutline(@NonNull StateName terminal, @NonNull TransitionName transition) { }
