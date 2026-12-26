package io.github.graphmaquina.api;

import io.github.graphmaquina.name.ConditionName;
import lombok.NonNull;

/** A {@link WatchCondition} paired with the name used to identify it in diagnostics and messages. */
public record NamedCondition<E, P, Q extends Enum<Q>, U extends Enum<U>>(
        @NonNull ConditionName name, @NonNull WatchCondition<E, P, Q, U> condition) { }
