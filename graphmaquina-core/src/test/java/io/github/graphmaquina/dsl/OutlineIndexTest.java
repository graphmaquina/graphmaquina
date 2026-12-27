package io.github.graphmaquina.dsl;

import static io.github.graphmaquina.dsl.OutlineParts.MACHINE;
import static io.github.graphmaquina.dsl.OutlineParts.move;
import static io.github.graphmaquina.fixtures.LetterEdges.X;
import static io.github.graphmaquina.fixtures.LetterEdges.Y;
import static io.github.graphmaquina.fixtures.Letters.A;
import static io.github.graphmaquina.fixtures.Letters.B;
import static io.github.graphmaquina.fixtures.Letters.C;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.fixtures.LetterEdges;
import io.github.graphmaquina.fixtures.Letters;
import io.github.graphmaquina.graph.Numbering;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The per-validation index has to answer exactly what the outline answers, invalid data included: two edges
 * that share a key stay both, in declaration order, because it is the validator that reports the duplicate.
 */
class OutlineIndexTest {

    private static final TransitionOutline FIRST = move(A, X, B);
    private static final TransitionOutline SECOND = move(A, X, C);

    private static OutlineIndex index() {
        MachineOutline outline = new MachineOutline(MACHINE, List.of(A, B, C), List.of(X), A, Set.of(),
                Set.of(), List.of(FIRST, SECOND), List.of(), List.of());
        return new OutlineIndex(outline);
    }

    @Test
    void keepsNonContiguousEdgesForTheSameStateInDeclarationOrder() {
        TransitionOutline between = move(B, X, C);
        MachineOutline outline = new MachineOutline(MACHINE, List.of(A, B, C), List.of(X), A, Set.of(),
                Set.of(), List.of(FIRST, between, SECOND), List.of(), List.of());
        OutlineIndex index = new OutlineIndex(outline);
        assertEquals(List.of(FIRST, SECOND), index.outgoing(A));
        assertEquals(List.of(between), index.outgoing(B));
    }

    @Test
    void keepsEveryEdgeThatLeavesAStateInDeclarationOrder() {
        assertEquals(List.of(FIRST, SECOND), index().outgoing(A));
    }

    @Test
    void readsTheDeclarationIndexOfStatesAndIdentifiers() {
        OutlineIndex index = index();
        assertEquals(0, index.stateIndex(A));
        assertEquals(2, index.stateIndex(C));
        assertEquals(0, index.transitionIndex(X));
    }

    @Test
    void aStateWithoutEdgesAndAnUnknownNameAnswerTheSameWayTheOutlineDoes() {
        OutlineIndex index = index();
        assertEquals(List.of(), index.outgoing(B));
        assertEquals(List.of(), index.outgoing(Letters.Z));
        assertEquals(-1, index.stateIndex(Letters.Z));
        assertEquals(-1, index.transitionIndex(LetterEdges.Z));
    }

    @Test
    void theTopologyCollapsesTheParallelEdgesAndKeepsTheDeclaredOrder() {
        assertEquals(List.of(B, C), List.copyOf(index().topology().successors(A)));
    }

    /** The names of an outline's states are a type of the library, which the numbered searches must admit. */
    @Test
    void theTopologyIsSearchedOverItsNumberedForm() {
        assertTrue(Numbering.isNumbered(index().topology()));
    }

    @Test
    void theOutlineAnswersTheIndexOfAnIdentifierAsTheIndexDoes() {
        MachineOutline outline = new MachineOutline(MACHINE, List.of(A), List.of(X, Y), A, Set.of(), Set.of(),
                List.of(), List.of(), List.of());
        OutlineIndex index = new OutlineIndex(outline);
        List<TransitionName> asked = List.of(X, Y, LetterEdges.Z);
        assertEquals(List.of(0, 1, -1), asked.stream().map(outline::indexOfTransition).toList());
        assertEquals(List.of(0, 1, -1), asked.stream().map(index::transitionIndex).toList());
    }
}
