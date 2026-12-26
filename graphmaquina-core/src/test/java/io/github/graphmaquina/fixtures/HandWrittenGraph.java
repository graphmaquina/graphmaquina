package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.StatePolicy;
import io.github.graphmaquina.api.SubmachineSpec;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.api.WatchSpec;
import io.github.graphmaquina.graph.DirectedGraph;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/**
 * A GraphDefinition written by hand, which nothing validates: it answers what another graph does, except for the
 * methods a test overrides to answer what the DSL would refuse.
 *
 * @param <E> entity of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor
public class HandWrittenGraph<E, S extends Enum<S>, T extends Enum<T>> implements GraphDefinition<E, S, T> {

    private final GraphDefinition<E, S, T> graph;

    @Override
    public MachineKey<E, S, T> key() { return graph.key(); }

    @Override
    public S initial() { return graph.initial(); }

    @Override
    public Set<S> terminals() { return graph.terminals(); }

    @Override
    public DirectedGraph<S, T> graph() { return graph.graph(); }

    @Override
    public List<TransitionSpec<E, S, T>> transitions() { return graph.transitions(); }

    @Override
    public List<TransitionSpec<E, S, T>> outgoingFrom(S state) { return graph.outgoingFrom(state); }

    @Override
    public List<TransitionSpec<E, S, T>> automaticFrom(S state) { return graph.automaticFrom(state); }

    @Override
    public Optional<TransitionSpec<E, S, T>> findTransition(S from, T transition) {
        return graph.findTransition(from, transition);
    }

    @Override
    public StatePolicy<S, T> policy(S state) { return graph.policy(state); }

    @Override
    public Optional<WatchSpec<E, S, T, ?, ?, ?>> watch(S state) { return graph.watch(state); }

    @Override
    public Optional<SubmachineSpec<E, S, T, ?, ?, ?>> submachine(S state) { return graph.submachine(state); }

    @Override
    public boolean hasAsync() { return graph.hasAsync(); }

    @Override
    public AutomaticChain automaticChain() { return graph.automaticChain(); }
}
