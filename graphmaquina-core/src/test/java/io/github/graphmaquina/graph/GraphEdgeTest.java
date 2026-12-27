package io.github.graphmaquina.graph;

import static io.github.graphmaquina.fixtures.Letters.A;
import static io.github.graphmaquina.fixtures.Letters.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.name.StateName;
import org.junit.jupiter.api.Test;

/** Null refusals and value equality of {@code GraphEdge}. */
class GraphEdgeTest {

    @Test
    void rejectsNullFrom() {
        NullPointerException error = assertThrows(NullPointerException.class, () -> new GraphEdge<StateName>(null, B));
        assertTrue(error.getMessage().startsWith("from"), error.getMessage());
    }

    @Test
    void rejectsNullTo() {
        NullPointerException error = assertThrows(NullPointerException.class, () -> new GraphEdge<StateName>(A, null));
        assertTrue(error.getMessage().startsWith("to"), error.getMessage());
    }

    @Test
    void equalsByValue() {
        assertEquals(new GraphEdge<>(A, B), new GraphEdge<>(A, B));
    }
}
