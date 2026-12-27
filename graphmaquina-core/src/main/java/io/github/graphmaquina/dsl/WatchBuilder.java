package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.NamedCondition;
import io.github.graphmaquina.api.WatchCondition;
import io.github.graphmaquina.name.ConditionName;

/**
 * Stage that declares the rules of a watch, one condition at a time. Each {@code when(...)} needs its
 * {@code execute(...)}: a condition left without one is reported as SG404 rather than dropped or replaced. Once
 * the graph is built, {@code when(...)} and {@code execute(...)} throw {@link IllegalStateException}.
 */
public interface WatchBuilder<E, S extends Enum<S>, T extends Enum<T>, P, Q extends Enum<Q>, U extends Enum<U>> {

    WatchRuleBuilder<E, S, T, P, Q, U> when(NamedCondition<E, P, Q, U> condition);

    WatchRuleBuilder<E, S, T, P, Q, U> when(ConditionName name, WatchCondition<E, P, Q, U> condition);

    /** Returns to the graph. It closes nothing: until {@code build()}, this stage still adds rules to the watch. */
    GraphBuilder<E, S, T> endWatch();
}
