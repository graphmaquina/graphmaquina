package io.github.graphmaquina.dsl;

import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.RETOUCH;
import static io.github.graphmaquina.fixtures.DocTransition.SEND_BACK;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocNames;
import io.github.graphmaquina.fixtures.DocReasons;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/**
 * The build rules of gates and external edges: a gate is a self-loop with guards at most (SG111), an external edge a
 * plain edge to another state (SG112), all edges of one identifier are of one kind (SG113), and no failure route,
 * exit or watch rule names a gate or an external edge (SG114). A gate is no cycle and no exit of a non-terminal state,
 * while an external edge counts for both; a second gate or external mark is SG507.
 */
class EdgeKindValidationTest {

    private static GraphBuilder<Doc, DocStatus, DocTransition> docs() {
        return StateGraph.define(DOCS).initial(DRAFT).terminal(ARCHIVED)
                .statePolicy(DRAFT, DocReasons.DRAFT_SUBMITTED)
                .statePolicy(REVIEW, DocReasons.REVIEW_PUBLISHED)
                .statePolicy(PUBLISHED, DocReasons.PUBLICATION_ARCHIVED);
    }

    /** DRAFT submits, REVIEW publishes, PUBLISHED archives; {@code extra} adds the edges under test. */
    private static GraphBuilder<Doc, DocStatus, DocTransition> with(
            UnaryOperator<GraphBuilder<Doc, DocStatus, DocTransition>> extra) {
        return extra.apply(docs()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition());
    }

    private static List<DiagnosticCode> codes(GraphBuilder<Doc, DocStatus, DocTransition> builder) {
        return assertThrows(InvalidGraphException.class, builder::build).codes();
    }

    /** The one problem that {@code builder} reports, as {@code code: message}. */
    private static String problem(GraphBuilder<Doc, DocStatus, DocTransition> builder) {
        List<InvalidGraphException.Problem> problems =
                assertThrows(InvalidGraphException.class, builder::build).problems();
        assertEquals(1, problems.size(), problems.toString());
        return problems.get(0).code() + ": " + problems.get(0).message();
    }

    private static final List<DiagnosticCode> GATE_FAULT = List.of(DiagnosticCode.SG111);
    private static final List<DiagnosticCode> EXTERNAL_FAULT = List.of(DiagnosticCode.SG112);

    @Test
    void sg111AGateThatIsNoSelfLoop() {
        assertEquals(GATE_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(RETOUCH, REVIEW, PUBLISHED).gate().endTransition())));
    }

    @Test
    void sg111AGateWithAnAction() {
        assertEquals(GATE_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(RETOUCH, REVIEW, REVIEW).gate()
                        .action(new ActionName("touch"),
                                (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                        .endTransition())));
    }

    @Test
    void sg111AnAutomaticGate() {
        assertEquals(GATE_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(RETOUCH, REVIEW, REVIEW).gate().automatic().endTransition())));
    }

    @Test
    void sg111AGateWithAHook() {
        assertEquals(GATE_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(RETOUCH, REVIEW, REVIEW).gate().afterCommit(new HookName("notify"), (Doc doc) -> { })
                        .endTransition())));
    }

    @Test
    void sg111AGateThatIsAlsoExternal() {
        assertEquals(GATE_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(RETOUCH, REVIEW, REVIEW).gate().external().endTransition())));
    }

    @Test
    void sg112AnExternalSelfLoop() {
        assertEquals(EXTERNAL_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(RETOUCH, REVIEW, REVIEW).external().endTransition().allowsCycle(REVIEW))));
    }

    @Test
    void sg112AnExternalEdgeWithAGuard() {
        assertEquals(EXTERNAL_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(SEND_BACK, PUBLISHED, DRAFT).external()
                        .guard(CallbackNames.OPEN,
                                (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.pass())
                        .endTransition()
                        .allowsCycle(DRAFT))));
    }

    @Test
    void sg112AnExternalEdgeWithAnAction() {
        assertEquals(EXTERNAL_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(SEND_BACK, PUBLISHED, DRAFT).external()
                        .action(new ActionName("touch"),
                                (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                        .endTransition()
                        .allowsCycle(DRAFT))));
    }

    @Test
    void sg112AnAutomaticExternalEdge() {
        assertEquals(EXTERNAL_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(SEND_BACK, PUBLISHED, DRAFT).external().automatic().endTransition()
                        .allowsCycle(DRAFT))));
    }

    @Test
    void sg112AnExternalEdgeWithAHook() {
        assertEquals(EXTERNAL_FAULT, codes(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(SEND_BACK, PUBLISHED, DRAFT).external().afterCommit(new HookName("notify"),
                        (Doc doc) -> { })
                        .endTransition()
                        .allowsCycle(DRAFT))));
    }

    @Test
    void sg113AnIdentifierOfTwoKinds() {
        assertEquals(List.of(DiagnosticCode.SG113), codes(with(
                (GraphBuilder<Doc, DocStatus, DocTransition> graph) -> graph
                        .transition(RETOUCH, REVIEW, REVIEW).gate().endTransition()
                        .transition(RETOUCH, DRAFT, PUBLISHED).endTransition())));
    }

    /** The message says of which kind the identifier is from each of its states, in the order of the states. */
    @Test
    void sg113NamesTheKindOfTheIdentifierFromEachState() {
        assertEquals(DiagnosticCode.SG113 + ": RETOUCH is ordinary from DRAFT and a gate from REVIEW and external from"
                + " PUBLISHED; all edges of one identifier are of one kind", problem(with(
                (GraphBuilder<Doc, DocStatus, DocTransition> graph) -> graph
                        .transition(RETOUCH, DRAFT, PUBLISHED).endTransition()
                        .transition(RETOUCH, REVIEW, REVIEW).gate().endTransition()
                        .transition(RETOUCH, PUBLISHED, DRAFT).external().endTransition()
                        .allowsCycle(DRAFT))));
    }

    private static final StateName DONE = new StateName("DONE");
    private static final TransitionName FINISH = new TransitionName("FINISH");

    /**
     * DRAFT submits, REVIEW is gated by RETOUCH and finishes, DONE is terminal; {@code watches} and
     * {@code submachines} are the rules under test.
     */
    private static List<DiagnosticCode> outlineCodes(List<WatchOutline> watches, List<SubmachineOutline> submachines) {
        TransitionOutline gate = new TransitionOutline(DocNames.REVIEW, DocNames.RETOUCH, DocNames.REVIEW,
                TransitionKind.MOVE, Optional.empty(), List.of(), false, false, false, List.of(), true, false, false);
        MachineOutline outline = new MachineOutline(new MachineName("docs"),
                List.of(DocNames.DRAFT, DocNames.REVIEW, DONE), List.of(DocNames.SUBMIT, DocNames.RETOUCH, FINISH),
                DocNames.DRAFT, Set.of(DONE), Set.of(),
                List.of(OutlineParts.move(DocNames.DRAFT, DocNames.SUBMIT, DocNames.REVIEW), gate,
                        OutlineParts.move(DocNames.REVIEW, FINISH, DONE)),
                List.of(new PolicyOutline(DocNames.DRAFT, DocReasons.DRAFT_SUBMITTED, Map.of()),
                        new PolicyOutline(DocNames.REVIEW, "a review finishes", Map.of()),
                        new PolicyOutline(DONE, "a finished doc stays", Map.of())),
                watches, submachines, List.of(), AutomaticChain.AFTER_COMMIT);
        return MachineOutlineValidator.validate(outline).stream().map(InvalidGraphException.Problem::code).toList();
    }

    private static final List<DiagnosticCode> UNTAKEABLE = List.of(DiagnosticCode.SG114);

    @Test
    void sg114AWatchRuleThatExecutesAGate() {
        assertEquals(UNTAKEABLE,
                outlineCodes(List.of(new WatchOutline(DocNames.REVIEW, List.of(DocNames.RETOUCH))), List.of()));
    }

    @Test
    void sg114AnExitThatNamesAGate() {
        StateName passed = new StateName("PASSED");
        assertEquals(UNTAKEABLE, outlineCodes(List.of(), List.of(new SubmachineOutline(DocNames.REVIEW,
                new MachineName("checks"), List.of(passed), List.of(new ExitOutline(passed, DocNames.RETOUCH))))));
    }

    @Test
    void sg114AFailureRouteThatNamesAGate() {
        assertEquals(UNTAKEABLE, codes(docs()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(RETOUCH, REVIEW, REVIEW).gate().endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                .action(CallbackNames.PUBLISH,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                .onFailure(RETOUCH)
                .endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()));
    }

    @Test
    void sg114AFailureRouteThatNamesAnExternalEdge() {
        assertEquals(UNTAKEABLE, codes(docs()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED)
                .action(new ActionName("archive"),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                .onFailure(SEND_BACK)
                .endTransition()
                .transition(SEND_BACK, PUBLISHED, DRAFT).external().endTransition()
                .allowsCycle(DRAFT)));
    }

    /** REVIEW publishes with an action whose onFailure names RETOUCH, the edge that {@code retouch} declares. */
    private static GraphBuilder<Doc, DocStatus, DocTransition> publishFailingInto(
            UnaryOperator<GraphBuilder<Doc, DocStatus, DocTransition>> retouch) {
        return retouch.apply(docs()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                .action(CallbackNames.PUBLISH,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                .onFailure(RETOUCH)
                .endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition());
    }

    @Test
    void sg114SaysWhetherTheNamedEdgeIsAGateOrExternal() {
        String route = DiagnosticCode.SG114 + ": REVIEW -PUBLISH-> PUBLISHED declares onFailure = RETOUCH, but ";
        assertEquals(route + "REVIEW -RETOUCH-> REVIEW is a gate, which this machine never takes",
                problem(publishFailingInto((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                        graph.transition(RETOUCH, REVIEW, REVIEW).gate().endTransition())));
        assertEquals(route + "REVIEW -RETOUCH-> ARCHIVED is external, which this machine never takes",
                problem(publishFailingInto((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                        graph.transition(RETOUCH, REVIEW, ARCHIVED).external().endTransition())));
    }

    @Test
    void aStateWhoseOnlyEdgeIsAGateIsStillSg202() {
        assertEquals(List.of(DiagnosticCode.SG202), codes(docs()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(RETOUCH, REVIEW, REVIEW).gate().endTransition()
                .transition(PUBLISH, DRAFT, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()));
    }

    @Test
    void aGateOnATerminalIsSg202() {
        assertEquals(List.of(DiagnosticCode.SG202), codes(with(
                (GraphBuilder<Doc, DocStatus, DocTransition> graph) -> graph
                        .transition(RETOUCH, ARCHIVED, ARCHIVED).gate().endTransition())));
    }

    @Test
    void anExternalEdgeCountsForCycles() {
        assertEquals(List.of(DiagnosticCode.SG204), codes(with(
                (GraphBuilder<Doc, DocStatus, DocTransition> graph) -> graph
                        .transition(SEND_BACK, PUBLISHED, DRAFT).external().endTransition())));
    }

    @Test
    void aSecondGateMarkIsSg507() {
        assertEquals(List.of(DiagnosticCode.SG507), codes(with(
                (GraphBuilder<Doc, DocStatus, DocTransition> graph) -> graph
                        .transition(RETOUCH, REVIEW, REVIEW).gate().gate().endTransition())));
    }

    @Test
    void aSecondExternalMarkIsSg507() {
        assertEquals(DiagnosticCode.SG507 + ": PUBLISHED -SEND_BACK-> DRAFT declares 2 external marks, but an edge has"
                + " at most one", problem(with((GraphBuilder<Doc, DocStatus, DocTransition> graph) ->
                graph.transition(SEND_BACK, PUBLISHED, DRAFT).external().external().endTransition()
                        .allowsCycle(DRAFT))));
    }
}
