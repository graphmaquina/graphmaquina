package io.github.graphmaquina.dsl;

import static io.github.graphmaquina.dsl.DocOutlines.CATALOG;
import static io.github.graphmaquina.dsl.DocOutlines.MACHINE;
import static io.github.graphmaquina.dsl.DocOutlines.STATES;
import static io.github.graphmaquina.dsl.OutlineParts.action;
import static io.github.graphmaquina.dsl.OutlineParts.move;
import static io.github.graphmaquina.dsl.OutlineParts.policies;
import static io.github.graphmaquina.dsl.OutlineParts.recovering;
import static io.github.graphmaquina.fixtures.DocNames.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocNames.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocNames.DISCARD;
import static io.github.graphmaquina.fixtures.DocNames.DRAFT;
import static io.github.graphmaquina.fixtures.DocNames.PUBLISH;
import static io.github.graphmaquina.fixtures.DocNames.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocNames.RETOUCH;
import static io.github.graphmaquina.fixtures.DocNames.REVIEW;
import static io.github.graphmaquina.fixtures.DocNames.SEND_BACK;
import static io.github.graphmaquina.fixtures.DocNames.SUBMIT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The outline is the shared model: the DSL and the processor both normalise to it before validating. */
class MachineOutlineValidatorTest {

    private static final StateName A = new StateName("A");
    private static final StateName A_SLASH_X = new StateName("A/X");
    private static final StateName END = new StateName("END");
    private static final TransitionName X_SLASH_Y = new TransitionName("X/Y");
    private static final TransitionName Y = new TransitionName("Y");
    private static final TransitionName GO = new TransitionName("GO");

    private static List<DiagnosticCode> codes(List<InvalidGraphException.Problem> problems) {
        List<DiagnosticCode> codes = new ArrayList<>();
        for (InvalidGraphException.Problem problem : problems) {
            codes.add(problem.code());
        }
        return codes;
    }

    @Test
    void validOutlineHasNoProblems() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW), action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(), MachineOutlineValidator.validate(outline));
    }

    @Test
    void reportsStructuralCodesSortedByCodeAndState() {
        MachineOutline outline = new MachineOutline(MACHINE, STATES, CATALOG, DRAFT,
                Set.of(ARCHIVED, PUBLISHED), Set.of(ARCHIVED),
                List.of(move(DRAFT, SUBMIT, REVIEW), action(REVIEW, PUBLISH, PUBLISHED, Optional.of(ARCHIVE)),
                        move(PUBLISHED, ARCHIVE, ARCHIVED)),
                policies(STATES),
                List.of(new WatchOutline(ARCHIVED, List.of(SUBMIT))));
        List<InvalidGraphException.Problem> problems = MachineOutlineValidator.validate(outline);
        // SG202: PUBLISHED is terminal but declares ARCHIVE; SG205: ARCHIVED is in no cycle;
        // SG301: no ARCHIVE leaves REVIEW; SG401: no SUBMIT leaves ARCHIVED; SG402: ARCHIVED is terminal and watches.
        assertEquals(List.of(DiagnosticCode.SG202, DiagnosticCode.SG205, DiagnosticCode.SG301,
                DiagnosticCode.SG401, DiagnosticCode.SG402), codes(problems));
        assertTrue(problems.get(0).message().contains("PUBLISHED is terminal but declares [ARCHIVE]"));
    }

    @Test
    void unreachableAndUnallowedCycle() {
        MachineOutline outline = DocOutlines.of(Set.of(),
                move(DRAFT, SUBMIT, REVIEW), move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        List<InvalidGraphException.Problem> problems = MachineOutlineValidator.validate(outline);
        assertEquals(List.of(DiagnosticCode.SG203, DiagnosticCode.SG203, DiagnosticCode.SG204),
                codes(problems));
        assertTrue(problems.get(0).message().startsWith("PUBLISHED is unreachable"));
        assertTrue(problems.get(2).message().contains("[DRAFT, REVIEW, DRAFT]"));
    }

    @Test
    void duplicateKeysAndBlankReasonsAreReportedOnTheOutlineToo() {
        MachineOutline outline = new MachineOutline(MACHINE, STATES, CATALOG, DRAFT, Set.of(ARCHIVED),
                Set.of(REVIEW),
                List.of(move(DRAFT, SUBMIT, REVIEW), move(DRAFT, SUBMIT, PUBLISHED),
                        action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()), move(REVIEW, SEND_BACK, DRAFT),
                        move(PUBLISHED, ARCHIVE, ARCHIVED)),
                List.of(new PolicyOutline(DRAFT, " ", Map.of(PUBLISH, "not from a draft")),
                        new PolicyOutline(DRAFT, "twice", Map.of()),
                        new PolicyOutline(REVIEW, "in review", Map.of(PUBLISH, "already declared")),
                        new PolicyOutline(PUBLISHED, "published", Map.of()),
                        new PolicyOutline(ARCHIVED, "archived", Map.of())),
                List.of());
        assertEquals(List.of(DiagnosticCode.SG102, DiagnosticCode.SG102, DiagnosticCode.SG103,
                DiagnosticCode.SG702), codes(MachineOutlineValidator.validate(outline)));
    }

    /**
     * An element-level combination gets its own code, not a thrown record constructor: the processor normalises to
     * this model before it validates, so the model has to be able to hold what it is about to reject.
     */
    @Test
    void sg507OnFailureWithoutAnAction() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                new TransitionOutline(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, Optional.of(DISCARD)),
                new TransitionOutline(DRAFT, DISCARD, ARCHIVED, TransitionKind.MOVE, Optional.empty()),
                action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()), move(REVIEW, SEND_BACK, DRAFT),
                move(PUBLISHED, ARCHIVE, ARCHIVED));
        List<InvalidGraphException.Problem> problems = MachineOutlineValidator.validate(outline);
        assertEquals(List.of(DiagnosticCode.SG507), codes(problems));
        assertTrue(problems.get(0).message().contains("declares onFailure without an action"));
    }

    /**
     * A key is the pair (from, transition), not its printed form: {@code (A, X/Y)} and {@code (A/X, Y)} both print
     * {@code A/X/Y}, and must neither collide nor stand in for each other in any lookup.
     */
    @Test
    void namesHoldingASlashNeverMakeTwoKeysAlike() {
        List<PolicyOutline> policies = List.of(new PolicyOutline(A, "a", Map.of()),
                new PolicyOutline(A_SLASH_X, "ax", Map.of()), new PolicyOutline(END, "end", Map.of()));
        MachineOutline distinct = slashed(policies, List.of(), move(A, X_SLASH_Y, A_SLASH_X), move(A_SLASH_X, Y, END));
        assertEquals(List.of(), MachineOutlineValidator.validate(distinct));

        MachineOutline watched = slashed(policies, List.of(new WatchOutline(A_SLASH_X, List.of(Y))),
                move(A, X_SLASH_Y, A_SLASH_X), move(A_SLASH_X, X_SLASH_Y, END));
        assertEquals(List.of(DiagnosticCode.SG401), codes(MachineOutlineValidator.validate(watched)));

        MachineOutline rejecting = slashed(
                List.of(new PolicyOutline(A, "a", Map.of(X_SLASH_Y, "not from A")),
                        new PolicyOutline(A_SLASH_X, "ax", Map.of()), new PolicyOutline(END, "end", Map.of())),
                List.of(), move(A, GO, A_SLASH_X), move(A_SLASH_X, Y, END));
        assertEquals(List.of(), MachineOutlineValidator.validate(rejecting));

        MachineOutline recovering = slashed(policies, List.of(),
                action(A, GO, A_SLASH_X, Optional.of(X_SLASH_Y)), move(A_SLASH_X, Y, END));
        assertEquals(List.of(DiagnosticCode.SG301), codes(MachineOutlineValidator.validate(recovering)));

        MachineOutline ruled = slashed(policies, List.of(),
                recovering(A, GO, A_SLASH_X, TransitionKind.ACTION, Optional.empty(), X_SLASH_Y),
                move(A_SLASH_X, Y, END));
        assertEquals(List.of(DiagnosticCode.SG301), codes(MachineOutlineValidator.validate(ruled)));
    }

    /** The machine whose names hold a slash, from A to END through A/X. */
    private static MachineOutline slashed(List<PolicyOutline> policies, List<WatchOutline> watches,
            TransitionOutline... edges) {
        return new MachineOutline(new MachineName("M"), List.of(A, A_SLASH_X, END), List.of(X_SLASH_Y, Y, GO), A,
                Set.of(END), Set.of(), List.of(edges), policies, watches);
    }

    /** A rule and the onFailure may name the same recovery transition, as long as an edge with it leaves the origin. */
    @Test
    void recoveryTransitionsThatLeaveTheOriginAreValid() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.of(SEND_BACK), SEND_BACK),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(), MachineOutlineValidator.validate(outline));
    }

    @Test
    void sg301ARecoveryTransitionThatIsTheEdgesOwnKey() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), PUBLISH),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(new InvalidGraphException.Problem(DiagnosticCode.SG301,
                        "REVIEW -PUBLISH-> PUBLISHED declares recovery PUBLISH, which is its own key")),
                MachineOutlineValidator.validate(outline));
    }

    /** Each origin of an identifier is checked on its own: SEND_BACK leaves REVIEW, but not DRAFT. */
    @Test
    void sg301ARecoveryTransitionMissingFromOneOfTwoOrigins() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(DRAFT, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), SEND_BACK),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), SEND_BACK),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(new InvalidGraphException.Problem(DiagnosticCode.SG301,
                        "DRAFT -PUBLISH-> PUBLISHED declares recovery SEND_BACK, but no transition SEND_BACK leaves"
                                + " DRAFT")),
                MachineOutlineValidator.validate(outline));
    }

    /** Like onFailure without an action: reported as SG507, and the identifiers are not checked any further. */
    @Test
    void sg507RecoveryTransitionsWithoutAnAction() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                recovering(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, Optional.empty(), DISCARD),
                action(REVIEW, PUBLISH, PUBLISHED, Optional.empty()), move(REVIEW, SEND_BACK, DRAFT),
                move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(new InvalidGraphException.Problem(DiagnosticCode.SG507,
                        "DRAFT -SUBMIT-> REVIEW declares recover without an action")),
                MachineOutlineValidator.validate(outline));
    }

    /** Two rules that name the same recovery transition make one problem, not one per rule. */
    @Test
    void twoRulesSharingAMissingRecoveryTransitionAreReportedOnce() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), ARCHIVE, ARCHIVE),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(new InvalidGraphException.Problem(DiagnosticCode.SG301,
                        "REVIEW -PUBLISH-> PUBLISHED declares recovery ARCHIVE, but no transition ARCHIVE leaves"
                                + " REVIEW")),
                MachineOutlineValidator.validate(outline));
    }

    /** A rule and the onFailure that miss the same identifier are checked apart: two problems, rule first. */
    @Test
    void sg301ARuleAndTheOnFailureThatMissTheSameRecoveryTransition() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.of(ARCHIVE), ARCHIVE),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(
                        new InvalidGraphException.Problem(DiagnosticCode.SG301,
                                "REVIEW -PUBLISH-> PUBLISHED declares recovery"
                                + " ARCHIVE, but no transition ARCHIVE leaves REVIEW"),
                        new InvalidGraphException.Problem(DiagnosticCode.SG301,
                                "REVIEW -PUBLISH-> PUBLISHED declares onFailure ="
                                + " ARCHIVE, but no transition ARCHIVE leaves REVIEW")),
                MachineOutlineValidator.validate(outline));
    }

    /** On one edge the rules come first, in declaration order, and the onFailure last. */
    @Test
    void theRecoveryTransitionsOfAnEdgeAreReportedBeforeItsOnFailure() {
        MachineOutline outline = DocOutlines.of(Set.of(REVIEW),
                move(DRAFT, SUBMIT, REVIEW),
                recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.of(RETOUCH), DISCARD, ARCHIVE),
                move(REVIEW, SEND_BACK, DRAFT), move(PUBLISHED, ARCHIVE, ARCHIVED));
        assertEquals(List.of(
                        new InvalidGraphException.Problem(DiagnosticCode.SG301,
                                "REVIEW -PUBLISH-> PUBLISHED declares recovery"
                                + " DISCARD, but no transition DISCARD leaves REVIEW"),
                        new InvalidGraphException.Problem(DiagnosticCode.SG301,
                                "REVIEW -PUBLISH-> PUBLISHED declares recovery"
                                + " ARCHIVE, but no transition ARCHIVE leaves REVIEW"),
                        new InvalidGraphException.Problem(DiagnosticCode.SG301,
                                "REVIEW -PUBLISH-> PUBLISHED declares onFailure ="
                                + " RETOUCH, but no transition RETOUCH leaves REVIEW")),
                MachineOutlineValidator.validate(outline));
    }

    /** An edge keeps its own copy of the recovery transitions, in declaration order and with repeats. */
    @Test
    void anEdgeKeepsACopyOfItsRecoveryTransitions() {
        List<TransitionName> recoveries = new ArrayList<>(List.of(SEND_BACK, DISCARD, SEND_BACK));
        TransitionOutline edge = new TransitionOutline(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION,
                Optional.empty(), recoveries, false, false, false, List.of());
        recoveries.clear();
        assertEquals(List.of(SEND_BACK, DISCARD, SEND_BACK), edge.recoveryTransitions());
        assertThrows(UnsupportedOperationException.class, () -> edge.recoveryTransitions().add(ARCHIVE));
        assertEquals(List.of(), action(REVIEW, PUBLISH, PUBLISHED, Optional.of(SEND_BACK)).recoveryTransitions());
        NullPointerException error = assertThrows(NullPointerException.class, () -> new TransitionOutline(REVIEW,
                PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), null, false, false, false, List.of()));
        assertTrue(error.getMessage().startsWith("recoveryTransitions"), error.getMessage());
    }

    @Test
    void outlineMustUseKnownStatesAndIdentifiers() {
        MachineName machine = new MachineName("X");
        TransitionName unknown = new TransitionName("NOPE");
        assertThrows(IllegalArgumentException.class, () -> new MachineOutline(machine, STATES, CATALOG,
                new StateName("NOPE"), Set.of(), Set.of(), List.of(), List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new MachineOutline(machine, STATES, CATALOG, DRAFT, Set.of(),
                Set.of(), List.of(move(DRAFT, unknown, REVIEW)), List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new MachineOutline(machine, STATES, CATALOG, DRAFT, Set.of(),
                Set.of(), List.of(action(REVIEW, PUBLISH, PUBLISHED, Optional.of(unknown))), List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new MachineOutline(machine, STATES, CATALOG, DRAFT, Set.of(),
                Set.of(),
                List.of(recovering(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, Optional.empty(), unknown)),
                List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new MachineOutline(machine, STATES, CATALOG, DRAFT, Set.of(),
                Set.of(), List.of(), List.of(), List.of(new WatchOutline(DRAFT, List.of(unknown)))));
    }

    /** V states and V x degree declared edges: the outline holds exactly those, and validation accepts them. */
    @Test
    void aLargeOutlineHoldsExactlyItsDeclaredEdges() {
        MachineOutline outline = CirculantOutlines.of(500, 8, true);
        assertEquals(500 * 8, outline.transitions().size());
        assertEquals(8, outline.catalog().size());
        assertEquals(8, outline.outgoing(CirculantOutlines.state(0)).size());
        assertTrue(MachineOutlineValidator.validate(outline).isEmpty());
    }

    /**
     * The same graph without its cycle authorisations: one witness per cyclic component, not one message per
     * cycle. 500 states each leaving through eight identifiers hold far more cycles than could be listed.
     */
    @Test
    void anUnauthorizedLargeCycleReportsOneWitnessPerComponent() {
        List<InvalidGraphException.Problem> problems =
                MachineOutlineValidator.validate(CirculantOutlines.of(500, 8, false));
        assertEquals(List.of(DiagnosticCode.SG204), codes(problems));
        assertTrue(problems.get(0).message().startsWith("unauthorized cycle "));
    }

    private static TransitionOutline automatic(StateName from, TransitionName transition, StateName to,
            boolean guarded) {
        return new TransitionOutline(from, transition, to, TransitionKind.MOVE, Optional.empty(), List.of(), guarded,
                true, false, List.of());
    }

    private static MachineOutline withAutomatic(List<TransitionOutline> edges, List<AutomaticOrderOutline> orders) {
        return new MachineOutline(MACHINE, STATES, CATALOG, DRAFT, Set.of(ARCHIVED), Set.of(), edges,
                policies(STATES), List.of(), List.of(), orders);
    }

    @Test
    void theAutomaticRulesWaitForTheOtherStructuralChecks() {
        MachineOutline outline = withAutomatic(
                List.of(automatic(DRAFT, SUBMIT, REVIEW, false), automatic(DRAFT, DISCARD, ARCHIVED, false),
                        action(REVIEW, PUBLISH, PUBLISHED, Optional.of(RETOUCH)), move(PUBLISHED, ARCHIVE, ARCHIVED)),
                List.of());
        assertEquals(List.of(DiagnosticCode.SG301), codes(MachineOutlineValidator.validate(outline)));
    }

    @Test
    void anOrderedPairBuildsWithoutProblems() {
        MachineOutline outline = withAutomatic(
                List.of(automatic(DRAFT, SUBMIT, REVIEW, true), automatic(DRAFT, DISCARD, ARCHIVED, false),
                        move(REVIEW, PUBLISH, PUBLISHED), move(PUBLISHED, ARCHIVE, ARCHIVED)),
                List.of(new AutomaticOrderOutline(DRAFT, List.of(SUBMIT, DISCARD))));
        assertEquals(List.of(), MachineOutlineValidator.validate(outline));
    }

    @Test
    void aContinuationFlagWithoutAnOnFailureIsLeftToTheProducer() {
        TransitionOutline flagged = new TransitionOutline(DRAFT, SUBMIT, REVIEW, TransitionKind.ACTION,
                Optional.empty(), List.of(), false, false, true, List.of());
        MachineOutline outline = withAutomatic(List.of(flagged, move(REVIEW, PUBLISH, PUBLISHED),
                move(PUBLISHED, ARCHIVE, ARCHIVED)), List.of());
        assertEquals(List.of(), MachineOutlineValidator.validate(outline));
    }

    @Test
    void aRecoveryNamedByTwoRulesIsReportedOnceWhenOneOfThemContinues() {
        TransitionOutline twice = new TransitionOutline(DRAFT, SUBMIT, REVIEW, TransitionKind.ACTION,
                Optional.empty(), List.of(DISCARD, DISCARD), false, false, false, List.of(DISCARD));
        MachineOutline outline = withAutomatic(List.of(twice, move(DRAFT, DISCARD, ARCHIVED),
                move(REVIEW, PUBLISH, PUBLISHED), move(PUBLISHED, ARCHIVE, ARCHIVED)), List.of());
        assertEquals(List.of(DiagnosticCode.SG305), codes(MachineOutlineValidator.validate(outline)));
    }
}
