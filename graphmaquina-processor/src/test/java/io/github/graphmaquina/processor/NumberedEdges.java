package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.name.StateName;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Many edges between the same two states of a facade, each of an identifier of its own: {@code T0}, {@code T1}, and so
 * on.
 *
 * @param identifiers the identifiers, each after a comma, to go at the end of the transition enum
 * @param edges       a line for each edge, to go before the declaration of the facade
 */
record NumberedEdges(String identifiers, String edges) {

    /** {@code count} edges of {@code facade} that leave {@code from} and reach {@code to}. */
    static NumberedEdges of(int count, SimpleName facade, StateName from, StateName to) {
        return new NumberedEdges(
                IntStream.range(0, count).mapToObj((int index) -> ", T" + index).collect(Collectors.joining()),
                IntStream.range(0, count).mapToObj((int index) -> "@" + facade + "Graph.Transition(id = T" + index
                        + ", from = " + from + ", to = " + to + ")\n").collect(Collectors.joining()));
    }
}
