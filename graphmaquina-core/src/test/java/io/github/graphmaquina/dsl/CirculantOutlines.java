package io.github.graphmaquina.dsl;

import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * The large circulant outlines of the validator tests: {@code vertices} states in a ring, each leaving through
 * {@code degree} identifiers towards the next states, so that they hold far more cycles than could be listed.
 * {@link MachineOutlineValidatorTest} asserts on them and {@link OutlineValidationDifferentialTest} compares the
 * validator with its frozen oracle on the same ones.
 */
final class CirculantOutlines {

    private CirculantOutlines() { }

    /**
     * The outline of {@code vertices} states {@code s0}, {@code s1}, ..., each leaving through the identifiers
     * {@code step1} to {@code step<degree>} towards the next states; every state has a cycle authorisation when
     * {@code allowed}, none otherwise.
     */
    static MachineOutline of(int vertices, int degree, boolean allowed) {
        List<StateName> states = IntStream.range(0, vertices).mapToObj(CirculantOutlines::state).toList();
        List<TransitionName> catalog = IntStream.rangeClosed(1, degree).mapToObj(CirculantOutlines::step).toList();
        List<TransitionOutline> transitions = new ArrayList<>();
        List<PolicyOutline> policies = new ArrayList<>();
        for (int from = 0; from < vertices; from++) {
            for (int offset = 1; offset <= degree; offset++) {
                transitions.add(OutlineParts.move(state(from), step(offset), state((from + offset) % vertices)));
            }
            policies.add(new PolicyOutline(state(from), "no edge with that identifier leaves s" + from, Map.of()));
        }
        Set<StateName> cycleAllowed = allowed ? Set.copyOf(states) : Set.of();
        return new MachineOutline(new MachineName("circulant"), states, catalog, state(0), Set.of(), cycleAllowed,
                transitions, policies, List.of());
    }

    /** The state {@code s<index>}. */
    static StateName state(int index) {
        return new StateName("s" + index);
    }

    /** The identifier {@code step<offset>}, which leads {@code offset} states ahead. */
    private static TransitionName step(int offset) {
        return new TransitionName("step" + offset);
    }
}
