package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocReasons.PUBLICATION_ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedTexts.ARCHIVED_IS_TERMINAL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocMachines;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import org.junit.jupiter.api.Test;

/**
 * An external edge is one another system takes: it counts for the structure, so the state it enters is reachable,
 * while this machine never takes it, so a request or a check of its identifier answers as if the state had no edge
 * for it, with the state's policy.
 */
class ExternalEdgeTest {

    private static GraphDefinition<Doc, DocStatus, DocTransition> graph() {
        return docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).external().endTransition()
                .build();
    }

    @Test
    void anExternalEdgeMakesItsTargetReachable() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = graph();

        assertTrue(graph.findTransition(PUBLISHED, ARCHIVE).orElseThrow().external());
    }

    @Test
    void executeOfAnExternalEdgeIsNoTransition() {
        StateMachine<Doc, DocStatus, DocTransition> machine = DocMachines.registry(graph()).of(DOCS);
        Doc doc = new Doc(1, PUBLISHED);

        Outcome.Rejected<Doc, DocStatus, DocTransition> rejected =
                machine.execute(doc, ARCHIVE).asRejected().orElseThrow();

        assertEquals(RejectionKind.NO_TRANSITION, rejected.kind());
        assertEquals(PUBLICATION_ARCHIVED, rejected.reason().text());
        assertEquals(PUBLISHED, doc.status());
    }

    @Test
    void aCheckOfAnExternalEdgeIsNoTransition() {
        StateMachine<Doc, DocStatus, DocTransition> machine = DocMachines.registry(graph()).of(DOCS);

        Eligibility.Ineligible<Doc, DocStatus, DocTransition> refused =
                machine.eligibility(new Doc(1, PUBLISHED), ARCHIVE).asIneligible().orElseThrow();

        assertEquals(RejectionKind.NO_TRANSITION, refused.kind());
        assertEquals(PUBLICATION_ARCHIVED, refused.reason().text());
    }

    @Test
    void anEntityTheOtherSystemMovedAnswersFromItsNewState() {
        StateMachine<Doc, DocStatus, DocTransition> machine = DocMachines.registry(graph()).of(DOCS);

        Outcome.Rejected<Doc, DocStatus, DocTransition> rejected =
                machine.execute(new Doc(1, ARCHIVED), SUBMIT).asRejected().orElseThrow();

        assertEquals(ARCHIVED_IS_TERMINAL, rejected.reason().text());
    }
}
