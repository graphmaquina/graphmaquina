package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.SharedReasons.BLANK;
import static io.github.graphmaquina.fixtures.SharedReasons.NO;
import static io.github.graphmaquina.fixtures.SharedReasons.NOT_FROM_HERE;
import static io.github.graphmaquina.fixtures.SharedReasons.WIDER_BLANK;
import static io.github.graphmaquina.fixtures.SharedTexts.BLANK_REASON;
import static io.github.graphmaquina.fixtures.SharedTexts.DECLINED;
import static io.github.graphmaquina.fixtures.SharedTexts.ENTITY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import java.time.DayOfWeek;
import java.time.Month;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Contracts of the small API values: machine keys, action outcomes, guard results, action references, outcomes, state
 * policies and named conditions.
 */
class ValuesTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        WORDED("x"),
        WORDLESS(""),
        JANUARY_IS_CLOSED("January is closed");

        private final String text;
    }

    /** A second transition catalogue over the same state enum, to tell two machine keys apart. */
    enum Other { A }

    @Test
    void machineKeyToStringUsesSimpleNamesAndIdentityIncludesTheCatalogue() {
        MachineKey<String, DayOfWeek, Month> key = MachineKey.of(String.class, DayOfWeek.class, Month.class);
        assertEquals("String/DayOfWeek", key.toString());
        assertEquals(key, new MachineKey<>(String.class, DayOfWeek.class, Month.class));
        assertNotEquals(key, MachineKey.of(String.class, DayOfWeek.class, Other.class));
    }

    @Test
    void machineKeyRejectsNulls() {
        NullPointerException error = assertThrows(NullPointerException.class,
                () -> new MachineKey<String, DayOfWeek, Month>(null, DayOfWeek.class, Month.class));
        assertTrue(error.getMessage().startsWith("entity"), error.getMessage());
    }

    @Test
    void machineKeyRefusesAPrimitiveEntityType() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> MachineKey.of(int.class, DayOfWeek.class, Month.class));
        assertEquals("entity must be a reference type; use its wrapper class", error.getMessage());
    }

    @Test
    void actionOutcomeFailedRequiresReason() {
        assertEquals(new ActionOutcome.Ok(), ActionOutcome.ok());
        assertEquals(new ActionOutcome.Failed("x"), ActionOutcome.failed("x"));
        assertThrows(IllegalArgumentException.class, () -> ActionOutcome.failed("  "));
        NullPointerException error = assertThrows(NullPointerException.class, () -> ActionOutcome.failed(null));
        assertTrue(error.getMessage().startsWith("reason"), error.getMessage());
    }

    @Test
    void guardResultRejectRequiresReason() {
        assertEquals(new GuardResult.Pass(), GuardResult.pass());
        assertEquals(new GuardResult.Reject(Reason.WORDED, Optional.empty()), GuardResult.reject(Reason.WORDED));
        assertThrows(IllegalArgumentException.class, () -> GuardResult.reject(Reason.WORDLESS));
    }

    @Test
    void actionRefKnowsWhetherItIsAsync() {
        ActionRef<String, DayOfWeek, Month> sync =
                new ActionRef.Sync<>(CallbackNames.ACTION,
                (TransitionContext<String, DayOfWeek, Month> ctx) -> ActionOutcome.ok());
        ActionRef<String, DayOfWeek, Month> async = new ActionRef.Async<>(CallbackNames.OTHER_ACTION,
                (TransitionContext<String, DayOfWeek, Month> ctx) ->
                        java.util.concurrent.CompletableFuture.completedFuture(ActionOutcome.ok()));
        assertFalse(sync.isAsync());
        assertTrue(async.isAsync());
        assertEquals(new ActionName("A"), sync.name());
    }

    @Test
    void outcomeRecordedStateAndRequestFollowTheVariant() {
        Outcome<String, DayOfWeek, Month> applied = new Outcome.Applied<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                DayOfWeek.TUESDAY, List.of(), List.of());
        Outcome<String, DayOfWeek, Month> ignored =
                new Outcome.Ignored<>(ENTITY, DayOfWeek.MONDAY, IgnoreReason.NO_RULE_MATCHED);
        Outcome<String, DayOfWeek, Month> rejected = new Outcome.Rejected<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                NO, RejectionKind.NO_TRANSITION, Optional.empty());
        Outcome<String, DayOfWeek, Month> failed = new Outcome.Failed<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                DayOfWeek.TUESDAY, Month.MARCH, DayOfWeek.SUNDAY, DECLINED, Optional.empty(), List.of(), List.of());
        assertEquals(DayOfWeek.TUESDAY, applied.recordedState());
        assertEquals(DayOfWeek.MONDAY, ignored.recordedState());
        assertEquals(DayOfWeek.MONDAY, rejected.recordedState());
        assertEquals(DayOfWeek.SUNDAY, failed.recordedState());
        assertEquals(Optional.of(Month.JANUARY), applied.requestedTransition());
        assertEquals(Optional.empty(), ignored.requestedTransition());
        assertEquals(Optional.of(Month.JANUARY), rejected.requestedTransition());
        assertEquals(Optional.of(Month.JANUARY), failed.requestedTransition());
    }

    /** A guard rejection names its guard; an absent edge never does. */
    @Test
    void rejectionKindAndGuardAreConsistent() {
        assertThrows(IllegalArgumentException.class, () -> new Outcome.Rejected<String, DayOfWeek, Month>(ENTITY,
                DayOfWeek.MONDAY, Month.JANUARY, NO, RejectionKind.NO_TRANSITION,
                Optional.of(CallbackNames.GUARD)));
        assertThrows(IllegalArgumentException.class, () -> new Outcome.Rejected<String, DayOfWeek, Month>(ENTITY,
                DayOfWeek.MONDAY, Month.JANUARY, NO, RejectionKind.GUARD, Optional.empty()));
    }

    @Test
    void statePolicyFallsBackToItsDefaultReason() {
        StatePolicy<DayOfWeek, Month> policy = new StatePolicy<>(DayOfWeek.MONDAY, NOT_FROM_HERE,
                Map.of(Month.JANUARY, Reason.JANUARY_IS_CLOSED));
        assertEquals(Reason.JANUARY_IS_CLOSED, policy.reasonFor(Month.JANUARY));
        assertEquals(NOT_FROM_HERE, policy.reasonFor(Month.MARCH));
        assertThrows(IllegalArgumentException.class,
                () -> new StatePolicy<DayOfWeek, Month>(DayOfWeek.MONDAY, BLANK, Map.of()));
    }

    /** A reason declared for one identifier is read like the default one, so it is refused blank the same way. */
    @Test
    void statePolicyRefusesABlankReasonForAnIdentifier() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new StatePolicy<DayOfWeek, Month>(DayOfWeek.MONDAY, NOT_FROM_HERE,
                        Map.of(Month.JANUARY, WIDER_BLANK)));
        assertEquals("the policy of MONDAY has a blank reason", error.getMessage());
    }

    /** The reason is what the caller reads about a routed failure: a blank one says nothing. */
    @Test
    void failedRefusesABlankReason() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new Outcome.Failed<String, DayOfWeek, Month>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY,
                        DayOfWeek.TUESDAY, Month.MARCH, DayOfWeek.SUNDAY, "", Optional.empty(), List.of(), List.of()));
        assertEquals(BLANK_REASON, error.getMessage());
    }

    @Test
    void namedConditionHelpersCarryTheirName() {
        NamedCondition<String, String, DayOfWeek, Month> all = WatchCondition.allIn(DayOfWeek.FRIDAY);
        assertEquals(new ConditionName("allIn FRIDAY"), all.name());
        assertEquals(new ConditionName("anyIn FRIDAY"),
                WatchCondition.<String, String, DayOfWeek, Month>anyIn(DayOfWeek.FRIDAY).name());
        assertEquals(new ConditionName("noneIn FRIDAY"),
                WatchCondition.<String, String, DayOfWeek, Month>noneIn(DayOfWeek.FRIDAY).name());
    }
}
