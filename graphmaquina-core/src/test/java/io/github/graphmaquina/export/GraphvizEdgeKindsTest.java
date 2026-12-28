package io.github.graphmaquina.export;

import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.RETOUCH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocGraphs;
import io.github.graphmaquina.fixtures.DocReasons;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.DotEdges;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * The DOT of a gate is a dotted self-loop whose label starts with {@code [gate]}, and that of an external edge a dashed
 * arrow whose label starts with {@code [external]}; a graph with neither draws no such style or part.
 */
class GraphvizEdgeKindsTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        ARCHIVE_RETIRES_A_PUBLICATION("the archive retires a publication");

        private final String text;
    }

    private static final String DOTTED = "style=dotted";
    private static final String GATE_MARK = "[gate]";
    private static final String EXTERNAL_MARK = "[external]";

    private static GraphDefinition<Doc, DocStatus, DocTransition> graph() {
        return StateGraph.define(DOCS).initial(DRAFT).terminal(ARCHIVED)
                .statePolicy(DRAFT, DocReasons.DRAFT_SUBMITTED)
                .statePolicy(REVIEW, DocReasons.REVIEW_PUBLISHED)
                .statePolicy(PUBLISHED, Reason.ARCHIVE_RETIRES_A_PUBLICATION)
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(RETOUCH, REVIEW, REVIEW).gate().endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).external().endTransition()
                .build();
    }

    private static String line(String dot, DocTransition identifier) {
        return dot.lines().filter((String line) -> line.contains(DotEdges.bold(identifier.name()))).findFirst()
                .orElseThrow(() -> new AssertionError("no edge " + identifier + " in\n" + dot));
    }

    @Test
    void aGateIsDottedAndMarked() {
        String gate = line(GraphvizExporter.render(GraphView.of(graph())), RETOUCH);

        assertTrue(gate.contains(DOTTED), gate);
        assertTrue(gate.contains(GATE_MARK), gate);
    }

    @Test
    void anExternalEdgeIsDashedAndMarked() {
        String external = line(GraphvizExporter.render(GraphView.of(graph())), ARCHIVE);

        assertTrue(external.contains("style=dashed"), external);
        assertTrue(external.contains(EXTERNAL_MARK), external);
    }

    @Test
    void aGraphWithNeitherDrawsNoSuchStyle() {
        String dot = GraphvizExporter.render(GraphView.of(DocGraphs.plain()));

        assertFalse(dot.contains(DOTTED), dot);
        assertFalse(dot.contains(GATE_MARK) || dot.contains(EXTERNAL_MARK), dot);
    }
}
