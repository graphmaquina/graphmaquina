package io.github.graphmaquina.dsl;

import static io.github.graphmaquina.dsl.OutlineParts.MACHINE;
import static io.github.graphmaquina.dsl.OutlineParts.action;
import static io.github.graphmaquina.dsl.OutlineParts.move;
import static io.github.graphmaquina.fixtures.LetterEdges.X;
import static io.github.graphmaquina.fixtures.LetterEdges.Z;
import static io.github.graphmaquina.fixtures.Letters.A;
import static io.github.graphmaquina.fixtures.Letters.B;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Characterizes the exact {@link IllegalArgumentException} messages, null handling and check order of
 * {@link MachineOutline}'s compact constructor, which looks references up in local {@link Set}s instead of
 * {@link List#contains}. These tests exist to prove that swap does not alter any observable outcome, and they pin
 * where in that order the recovery transitions of an edge are checked.
 */
class MachineOutlineConstructionTest {

    private static final List<StateName> STATES = List.of(A, B);
    private static final List<TransitionName> CATALOG = List.of(Z, X);
    private static final String STATES_REFUSED = "M: states must be non-empty and distinct";

    /** States that no outline declares, here or in {@link MachineOutlineValidatorTest}. */
    static final class NoState {
        static final StateName NOPE = new StateName("NOPE");
        static final StateName ALSO_NOPE = new StateName("ALSO_NOPE");
        static final StateName NOPE1 = new StateName("NOPE1");
        static final StateName NOPE2 = new StateName("NOPE2");
        static final StateName NOPE_TO = new StateName("NOPE_TO");
        static final StateName NOPE_STATE = new StateName("NOPE_STATE");
        static final StateName NOPE_POLICY_STATE = new StateName("NOPE_POLICY_STATE");
        static final StateName NOPE_WATCH_STATE = new StateName("NOPE_WATCH_STATE");

        private NoState() { }
    }

    /** Transitions that no outline declares, here or in {@link MachineOutlineValidatorTest}. */
    static final class NoTransition {
        static final TransitionName NOPE = new TransitionName(NoState.NOPE.value());
        static final TransitionName MISSING = new TransitionName("MISSING");
        static final TransitionName NOPE_ID = new TransitionName("NOPE_ID");
        static final TransitionName NOPE_FAIL = new TransitionName("NOPE_FAIL");
        static final TransitionName NOPE_RECOVERY = new TransitionName("NOPE_RECOVERY");
        static final TransitionName NOPE_REJECT = new TransitionName("NOPE_REJECT");
        static final TransitionName NOPE_TRANSITION = new TransitionName("NOPE_TRANSITION");

        private NoTransition() { }
    }

    private static TransitionOutline edgeWithRecoveries(TransitionName... recoveries) {
        return OutlineParts.recovering(A, Z, B, TransitionKind.ACTION, Optional.empty(), recoveries);
    }

    private static void assertRejected(String expectedMessage, Executable call) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, call);
        assertEquals(expectedMessage, error.getMessage());
    }

    // --- structural checks: emptiness and duplicates -----------------------------------------------------------

    @Test
    void emptyStatesAreRejected() {
        assertRejected(STATES_REFUSED,
                () -> new MachineOutline(MACHINE, List.of(), List.of(),
                A, Set.of(), Set.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void duplicateStatesAreRejected() {
        assertRejected(STATES_REFUSED, () -> new MachineOutline(MACHINE, List.of(A, A),
                List.of(), A, Set.of(), Set.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void duplicateCatalogIsRejected() {
        assertRejected("M: transition identifiers must be distinct", () -> new MachineOutline(MACHINE, STATES,
                List.of(X, X), A, Set.of(), Set.of(), List.of(), List.of(), List.of()));
    }

    // --- unknown references, each isolated so no other check can pre-empt it -----------------------------------

    @Test
    void unknownInitialIsRejected() {
        assertRejected("M: initial NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                NoState.NOPE, Set.of(), Set.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void unknownTerminalIsRejected() {
        assertRejected("M: terminal NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG, A,
                Set.of(NoState.NOPE), Set.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void unknownCycleAllowedIsRejected() {
        assertRejected("M: allowsCycle NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                A, Set.of(), Set.of(NoState.NOPE), List.of(), List.of(), List.of()));
    }

    @Test
    void unknownTransitionFromIsRejected() {
        assertRejected("M: transition.from NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(move(NoState.NOPE, Z, A)), List.of(), List.of()));
    }

    @Test
    void unknownTransitionToIsRejected() {
        assertRejected("M: transition.to NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                A, Set.of(), Set.of(), List.of(move(A, Z, NoState.NOPE)), List.of(), List.of()));
    }

    @Test
    void unknownOnFailureIsRejected() {
        assertRejected("M: transition.onFailure NOPE is not one of [Z, X]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(action(A, Z, B, Optional.of(NoTransition.NOPE))), List.of(),
                List.of()));
    }

    @Test
    void unknownRecoveryTransitionIsRejected() {
        assertRejected("M: transition.recovery NOPE is not one of [Z, X]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(edgeWithRecoveries(X, NoTransition.NOPE)), List.of(),
                List.of()));
    }

    @Test
    void unknownContinuingRecoveryIsRejected() {
        TransitionOutline edge = new TransitionOutline(A, Z, B, TransitionKind.ACTION, Optional.empty(),
                List.of(X), false, false, false, List.of(NoTransition.NOPE));
        assertRejected("M: transition.continuingRecovery NOPE is not one of [Z, X]", () -> new MachineOutline(MACHINE,
                STATES, CATALOG, A, Set.of(), Set.of(), List.of(edge), List.of(), List.of()));
    }

    @Test
    void unknownAutomaticOrderStateIsRejected() {
        assertRejected("M: automaticOrder.state NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new AutomaticOrderOutline(NoState.NOPE, List.of(Z)))));
    }

    @Test
    void unknownAutomaticOrderTransitionIsRejected() {
        assertRejected("M: automaticOrder.transition NOPE is not one of [Z, X]",
                () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new AutomaticOrderOutline(A, List.of(Z, NoTransition.NOPE)))));
    }

    @Test
    void unknownPolicyStateIsRejected() {
        assertRejected("M: policy.state NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                A, Set.of(), Set.of(), List.of(), List.of(new PolicyOutline(NoState.NOPE, Set.of())),
                List.of()));
    }

    @Test
    void unknownPolicyRejectionIsRejected() {
        assertRejected("M: policy.reject NOPE is not one of [Z, X]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                A, Set.of(), Set.of(), List.of(),
                List.of(new PolicyOutline(A, Set.of(NoTransition.NOPE))), List.of()));
    }

    /** An outline whose policy rejects {@code unknown}, in that order. */
    private static MachineOutline rejecting(TransitionName... unknown) {
        return new MachineOutline(MACHINE, STATES, CATALOG, A, Set.of(), Set.of(), List.of(),
                List.of(new PolicyOutline(A, new LinkedHashSet<>(List.of(unknown)))), List.of());
    }

    /**
     * Each of the two comes first once: a policy that lost the order of its identifiers would name the same one both
     * times, whichever its own order is.
     */
    @Test
    void theFirstUnknownPolicyRejectionIsNamed() {
        assertRejected("M: policy.reject NOPE is not one of [Z, X]",
                () -> rejecting(NoTransition.NOPE, NoTransition.MISSING));
        assertRejected("M: policy.reject MISSING is not one of [Z, X]",
                () -> rejecting(NoTransition.MISSING, NoTransition.NOPE));
    }

    @Test
    void aPolicyHoldsAnUnmodifiableCopyOfItsRejections() {
        Set<TransitionName> declared = new LinkedHashSet<>(CATALOG);
        PolicyOutline policy = new PolicyOutline(A, declared);
        declared.clear();
        assertEquals(Set.copyOf(CATALOG), policy.rejected());
        assertThrows(UnsupportedOperationException.class, () -> policy.rejected().clear());
        assertEquals("rejected identifier", assertThrows(NullPointerException.class,
                () -> new PolicyOutline(A, Collections.singleton(null))).getMessage());
    }

    @Test
    void unknownWatchStateIsRejected() {
        assertRejected("M: watch.state NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                A, Set.of(), Set.of(), List.of(), List.of(), List.of(new WatchOutline(NoState.NOPE, List.of()))));
    }

    @Test
    void unknownWatchTransitionIsRejected() {
        assertRejected("M: watch.transition NOPE is not one of [Z, X]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(), List.of(),
                List.of(new WatchOutline(A, List.of(NoTransition.NOPE)))));
    }

    /** The message renders the original declaration-order {@code catalog} list, never the lookup set's order. */
    @Test
    void reportsOriginalCatalogOrderOnUnknownTransition() {
        TransitionOutline edge = move(A, NoTransition.MISSING, B);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> new MachineOutline(
                MACHINE, List.of(A, B), List.of(Z, X), A, Set.of(B), Set.of(),
                List.of(edge), List.of(), List.of()));
        assertEquals("M: transition.id MISSING is not one of [Z, X]", error.getMessage());
    }

    // --- check order: when several defects coexist, the earliest one in source order is reported ---------------
    // This chains every membership check, adjacent pair by adjacent pair, in the constructor's exact order:
    // states -> catalog -> initial -> terminal -> allowsCycle -> (from -> to -> id -> onFailure -> recovery) per
    // edge -> (policy.state -> policy.reject) per policy -> (watch.state -> watch.transition) per watch.

    @Test
    void emptyStatesWinsOverDuplicateCatalog() {
        assertRejected(STATES_REFUSED, () -> new MachineOutline(MACHINE, List.of(),
                List.of(X, X), new StateName("whatever"), Set.of(), Set.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void duplicateCatalogWinsOverUnknownInitial() {
        assertRejected("M: transition identifiers must be distinct", () -> new MachineOutline(MACHINE, STATES,
                List.of(X, X), NoState.NOPE, Set.of(), Set.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void unknownInitialWinsOverUnknownTerminal() {
        assertRejected("M: initial NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                NoState.NOPE, Set.of(NoState.ALSO_NOPE), Set.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void unknownTerminalWinsOverUnknownCycleAllowed() {
        assertRejected("M: terminal NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG, A,
                Set.of(NoState.NOPE), Set.of(NoState.ALSO_NOPE), List.of(), List.of(), List.of()));
    }

    @Test
    void unknownCycleAllowedWinsOverUnknownTransitionFrom() {
        assertRejected("M: allowsCycle NOPE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES, CATALOG,
                A, Set.of(), Set.of(NoState.NOPE), List.of(move(NoState.ALSO_NOPE, Z, A)), List.of(), List.of()));
    }

    @Test
    void transitionFromWinsOverTransitionTo() {
        assertRejected("M: transition.from NOPE1 is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(move(NoState.NOPE1, Z, NoState.NOPE2)), List.of(), List.of()));
    }

    @Test
    void transitionToWinsOverTransitionId() {
        assertRejected("M: transition.to NOPE_TO is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(move(A, NoTransition.NOPE_ID, NoState.NOPE_TO)),
                List.of(), List.of()));
    }

    @Test
    void transitionIdWinsOverOnFailure() {
        assertRejected("M: transition.id NOPE_ID is not one of [Z, X]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(),
                List.of(action(A, NoTransition.NOPE_ID, B, Optional.of(NoTransition.NOPE_FAIL))),
                List.of(), List.of()));
    }

    @Test
    void onFailureWinsOverPolicyState() {
        assertRejected("M: transition.onFailure NOPE_FAIL is not one of [Z, X]", () -> new MachineOutline(MACHINE,
                STATES, CATALOG, A, Set.of(), Set.of(), List.of(action(A, Z, B, Optional.of(NoTransition.NOPE_FAIL))),
                List.of(new PolicyOutline(NoState.NOPE_POLICY_STATE, Set.of())), List.of()));
    }

    @Test
    void onFailureWinsOverRecovery() {
        assertRejected("M: transition.onFailure NOPE_FAIL is not one of [Z, X]", () -> new MachineOutline(MACHINE,
                STATES, CATALOG, A, Set.of(), Set.of(),
                List.of(new TransitionOutline(A, Z, B, TransitionKind.ACTION, Optional.of(NoTransition.NOPE_FAIL),
                        List.of(NoTransition.NOPE_RECOVERY), false, false, false, List.of())),
                List.of(), List.of()));
    }

    @Test
    void recoveryWinsOverPolicyState() {
        assertRejected("M: transition.recovery NOPE_RECOVERY is not one of [Z, X]", () -> new MachineOutline(MACHINE,
                STATES, CATALOG, A, Set.of(), Set.of(), List.of(edgeWithRecoveries(NoTransition.NOPE_RECOVERY)),
                List.of(new PolicyOutline(NoState.NOPE_POLICY_STATE, Set.of())), List.of()));
    }

    @Test
    void policyStateWinsOverPolicyRejection() {
        assertRejected("M: policy.state NOPE_STATE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(),
                List.of(new PolicyOutline(NoState.NOPE_STATE, Set.of(NoTransition.NOPE_REJECT))),
                List.of()));
    }

    @Test
    void policyRejectionWinsOverWatchState() {
        assertRejected("M: policy.reject NOPE_REJECT is not one of [Z, X]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(),
                List.of(new PolicyOutline(A, Set.of(NoTransition.NOPE_REJECT))),
                List.of(new WatchOutline(NoState.NOPE_WATCH_STATE, List.of()))));
    }

    @Test
    void watchStateWinsOverWatchTransition() {
        assertRejected("M: watch.state NOPE_STATE is not one of [A, B]", () -> new MachineOutline(MACHINE, STATES,
                CATALOG, A, Set.of(), Set.of(), List.of(), List.of(),
                List.of(new WatchOutline(NoState.NOPE_STATE, List.of(NoTransition.NOPE_TRANSITION)))));
    }

    // --- nulls: every record component is @NonNull; each is checked in declaration order -----------------------

    static Stream<Arguments> nullComponents() {
        return Stream.of(
                Arguments.of("name", (Executable) () -> new MachineOutline(null, STATES, CATALOG, A, Set.of(B),
                        Set.of(), List.of(), List.of(), List.of())),
                Arguments.of("states", (Executable) () -> new MachineOutline(MACHINE, null, CATALOG, A, Set.of(B),
                        Set.of(), List.of(), List.of(), List.of())),
                Arguments.of("catalog", (Executable) () -> new MachineOutline(MACHINE, STATES, null, A, Set.of(B),
                        Set.of(), List.of(), List.of(), List.of())),
                Arguments.of("initial", (Executable) () -> new MachineOutline(MACHINE, STATES, CATALOG, null,
                        Set.of(B), Set.of(), List.of(), List.of(), List.of())),
                Arguments.of("terminals", (Executable) () -> new MachineOutline(MACHINE, STATES, CATALOG, A, null,
                        Set.of(), List.of(), List.of(), List.of())),
                Arguments.of("cycleAllowed", (Executable) () -> new MachineOutline(MACHINE, STATES, CATALOG, A,
                        Set.of(B), null, List.of(), List.of(), List.of())),
                Arguments.of("transitions", (Executable) () -> new MachineOutline(MACHINE, STATES, CATALOG, A,
                        Set.of(B), Set.of(), null, List.of(), List.of())),
                Arguments.of("policies", (Executable) () -> new MachineOutline(MACHINE, STATES, CATALOG, A,
                        Set.of(B), Set.of(), List.of(), null, List.of())),
                Arguments.of("watches", (Executable) () -> new MachineOutline(MACHINE, STATES, CATALOG, A,
                        Set.of(B), Set.of(), List.of(), List.of(), null)));
    }

    @ParameterizedTest
    @MethodSource("nullComponents")
    void rejectsNullComponentWithParameterName(String parameterText, Executable call) {
        NullPointerException error = assertThrows(NullPointerException.class, call);
        assertTrue(error.getMessage().startsWith(parameterText), error.getMessage());
    }

    @Test
    void outgoingRefusesANullState() {
        MachineOutline outline = new MachineOutline(MACHINE, STATES, CATALOG, A, Set.of(B), Set.of(),
                List.of(move(A, Z, B)), List.of(), List.of());
        NullPointerException error = assertThrows(NullPointerException.class, () -> outline.outgoing(null));
        assertTrue(error.getMessage().startsWith("state"), error.getMessage());
    }
}
