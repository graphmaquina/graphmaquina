package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.SharedReasons.NO;
import static io.github.graphmaquina.fixtures.SharedTexts.ENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.NOT_HELD_IN_MONDAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.internal.EngineReason;
import java.time.DayOfWeek;
import java.time.Month;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The two rejection kinds a sub-machine adds, as values: their order in both enums, the code each maps to, the
 * explanation they give, and the guard they never carry.
 */
class SubmachineRejectionsTest {

    private static Outcome.Rejected<String, DayOfWeek, Month> rejected(RejectionKind kind, RejectionReason reason) {
        return new Outcome.Rejected<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY, reason, kind,
                Optional.empty());
    }

    /** The names are stable identifiers: the new constants follow the existing ones. */
    @Test
    void theNewKindsAndCodesFollowTheExistingOnes() {
        assertEquals(List.of(RejectionKind.NO_TRANSITION, RejectionKind.GUARD, RejectionKind.DETACHED,
                RejectionKind.RESERVED_EXIT), List.of(RejectionKind.values()));
        assertEquals(List.of(OutcomeCode.APPLIED, OutcomeCode.NO_TRANSITION, OutcomeCode.GUARD_REJECTED,
                        OutcomeCode.DETACHED, OutcomeCode.RESERVED_EXIT, OutcomeCode.FAILURE_ROUTED,
                        OutcomeCode.NO_WATCH, OutcomeCode.NO_RULE_MATCHED, OutcomeCode.NO_AUTOMATIC_TRANSITION,
                        OutcomeCode.NO_CANDIDATE_ADMITTED),
                List.of(OutcomeCode.values()));
        assertEquals(OutcomeStatus.REJECTED, OutcomeCode.DETACHED.status());
        assertEquals(OutcomeStatus.REJECTED, OutcomeCode.RESERVED_EXIT.status());
    }

    @Test
    void aDetachedRejectionReportsItsCodeAndReason() {
        Outcome.Rejected<String, DayOfWeek, Month> detached =
                rejected(RejectionKind.DETACHED, EngineReason.detached(List.of(DayOfWeek.MONDAY)));
        assertEquals(OutcomeCode.DETACHED, detached.code());
        assertEquals(OutcomeStatus.REJECTED, detached.status());
        assertEquals(Optional.of(NOT_HELD_IN_MONDAY), detached.explanation());
        assertEquals(Optional.empty(), detached.guard());
    }

    @Test
    void aReservedExitRejectionReportsItsCodeAndReason() {
        Outcome.Rejected<String, DayOfWeek, Month> reserved =
                rejected(RejectionKind.RESERVED_EXIT, EngineReason.reservedExit(Month.JANUARY, DayOfWeek.MONDAY));
        assertEquals(OutcomeCode.RESERVED_EXIT, reserved.code());
        assertEquals(OutcomeStatus.REJECTED, reserved.status());
        assertEquals(Optional.of("JANUARY leaves MONDAY only when its sub-machine ends"), reserved.explanation());
    }

    /** Only a guard rejection names a guard: every other kind refuses one, with its own name in the message. */
    @Test
    void everyKindButGuardRefusesAGuard() {
        for (RejectionKind kind : List.of(RejectionKind.NO_TRANSITION, RejectionKind.DETACHED,
                RejectionKind.RESERVED_EXIT)) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> new Outcome.Rejected<String, DayOfWeek, Month>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                            NO, kind, Optional.of(CallbackNames.GUARD)));
            assertEquals("a " + kind + " rejection carries no guard", error.getMessage());
        }
    }
}
