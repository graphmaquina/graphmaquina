package io.github.graphmaquina.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.graph.Numbering;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The per-validation index has to answer exactly what the outline answers, invalid data included: two edges
 * that share a key stay both, in declaration order, because it is the validator that reports the duplicate.
 */
class OutlineIndexTest {

    private static final TransitionOutline FIRST =
            NamedOutlines.edge("A", "X", "B", TransitionKind.MOVE, Optional.empty());
    private static final TransitionOutline SECOND =
            NamedOutlines.edge("A", "X", "C", TransitionKind.MOVE, Optional.empty());

    private static OutlineIndex index() {
        MachineOutline outline = NamedOutlines.machine("M", List.of("A", "B", "C"), List.of("X"), "A", Set.of(),
                Set.of(), List.of(FIRST, SECOND), List.of(), List.of());
        return new OutlineIndex(outline);
    }

    @Test
    void keepsNonContiguousEdgesForTheSameStateInDeclarationOrder() {
        TransitionOutline between = NamedOutlines.edge("B", "X", "C", TransitionKind.MOVE, Optional.empty());
        MachineOutline outline = NamedOutlines.machine("M", List.of("A", "B", "C"), List.of("X"), "A", Set.of(),
                Set.of(), List.of(FIRST, between, SECOND), List.of(), List.of());
        OutlineIndex index = new OutlineIndex(outline);
        assertEquals(List.of(FIRST, SECOND), index.outgoing(NamedOutlines.state("A")));
        assertEquals(List.of(between), index.outgoing(NamedOutlines.state("B")));
    }

    @Test
    void keepsEveryEdgeThatLeavesAStateInDeclarationOrder() {
        assertEquals(List.of(FIRST, SECOND), index().outgoing(NamedOutlines.state("A")));
    }

    @Test
    void readsTheDeclarationIndexOfStatesAndIdentifiers() {
        OutlineIndex index = index();
        assertEquals(0, index.stateIndex(NamedOutlines.state("A")));
        assertEquals(2, index.stateIndex(NamedOutlines.state("C")));
        assertEquals(0, index.transitionIndex(NamedOutlines.transition("X")));
    }

    @Test
    void aStateWithoutEdgesAndAnUnknownNameAnswerTheSameWayTheOutlineDoes() {
        OutlineIndex index = index();
        assertEquals(List.of(), index.outgoing(NamedOutlines.state("B")));
        assertEquals(List.of(), index.outgoing(NamedOutlines.state("Z")));
        assertEquals(-1, index.stateIndex(NamedOutlines.state("Z")));
        assertEquals(-1, index.transitionIndex(NamedOutlines.transition("Z")));
    }

    @Test
    void theTopologyCollapsesTheParallelEdgesAndKeepsTheDeclaredOrder() {
        assertEquals(NamedOutlines.states(List.of("B", "C")),
                List.copyOf(index().topology().successors(NamedOutlines.state("A"))));
    }

    /** The names of an outline's states are a type of the library, which the numbered searches must admit. */
    @Test
    void theTopologyIsSearchedOverItsNumberedForm() {
        assertTrue(Numbering.isNumbered(index().topology()));
    }

    @Test
    void theOutlineAnswersTheIndexOfAnIdentifierAsTheIndexDoes() {
        MachineOutline outline = NamedOutlines.machine("M", List.of("A"), List.of("X", "Y"), "A", Set.of(), Set.of(),
                List.of(), List.of(), List.of());
        OutlineIndex index = new OutlineIndex(outline);
        List<TransitionName> asked = NamedOutlines.transitions(List.of("X", "Y", "Z"));
        assertEquals(List.of(0, 1, -1), asked.stream().map(outline::indexOfTransition).toList());
        assertEquals(List.of(0, 1, -1), asked.stream().map(index::transitionIndex).toList());
    }
}
