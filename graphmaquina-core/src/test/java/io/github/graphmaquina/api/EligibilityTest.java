package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.CallbackNames.REVIEWED;
import static io.github.graphmaquina.fixtures.SharedTexts.ENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_ENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_KIND;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_TRANSITION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Contracts of the eligibility result: the invariants of the ineligible variant, which repeat those of a rejection,
 * what each variant explains, the narrowing accessors, and the null components both variants refuse.
 */
class EligibilityTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        /** The reason of every rejection. */
        NEEDS_REVIEW("needs review");

        private final String text;
    }

    /** The states of the fixture machine. */
    enum S { OPEN, DONE }

    /** The transition identifiers of the fixture machine. */
    enum T { GO }

    @Test
    void aGuardRejectionNamesItsGuard() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> new Eligibility.Ineligible<>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW,
                        Optional.empty(), RejectionKind.GUARD, Optional.empty()));
        assertEquals("a GUARD rejection names the guard that rejected", refused.getMessage());
    }

    /** Every kind of rejection but the one that names a guard. */
    static Set<RejectionKind> kindsWithoutAGuard() {
        return EnumSet.complementOf(EnumSet.of(RejectionKind.GUARD));
    }

    @ParameterizedTest
    @MethodSource("kindsWithoutAGuard")
    void onlyAGuardRejectionCarriesAGuard(RejectionKind kind) {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> new Eligibility.Ineligible<>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW,
                        Optional.empty(), kind, Optional.of(REVIEWED)));
        assertEquals("a " + kind + " rejection carries no guard", refused.getMessage());
    }

    @Test
    void aGuardRejectionKeepsTheGuardThatRejected() {
        Eligibility.Ineligible<String, S, T> ineligible =
                new Eligibility.Ineligible<>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW, Optional.empty(),
                        RejectionKind.GUARD, Optional.of(REVIEWED));
        assertEquals(RejectionKind.GUARD, ineligible.kind());
        assertEquals(Optional.of(REVIEWED), ineligible.guard());
    }

    @ParameterizedTest
    @MethodSource("kindsWithoutAGuard")
    void everyOtherKindIsIneligibleWithoutAGuard(RejectionKind kind) {
        Eligibility.Ineligible<String, S, T> ineligible =
                new Eligibility.Ineligible<>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW, Optional.empty(),
                        kind, Optional.empty());
        assertEquals(kind, ineligible.kind());
        assertEquals(Optional.empty(), ineligible.guard());
    }

    @Test
    void eligibleExplainsNothing() {
        Eligibility.Eligible<String, S, T> eligible = new Eligibility.Eligible<>(ENTITY, S.OPEN, T.GO);
        assertEquals(Optional.empty(), eligible.explanation());
        assertTrue(eligible.isEligible());
        assertTrue(eligible.asIneligible().isEmpty());
    }

    @Test
    void ineligibleExplainsItsReason() {
        Eligibility.Ineligible<String, S, T> ineligible = ineligible();
        assertEquals(Optional.of(Reason.NEEDS_REVIEW.text()), ineligible.explanation());
        assertFalse(ineligible.isEligible());
        assertSame(ineligible, ineligible.asIneligible().orElseThrow());
    }

    @Test
    void eachVariantNarrowsOnlyToItself() {
        Eligibility.Eligible<String, S, T> eligible = new Eligibility.Eligible<>(ENTITY, S.OPEN, T.GO);
        assertSame(eligible, eligible.asEligible().orElseThrow());
        assertTrue(ineligible().asEligible().isEmpty());
    }

    @Test
    void bothVariantsReportTheEntityTheStateAndTheTransitionAsked() {
        Eligibility<String, S, T> eligible = new Eligibility.Eligible<>(ENTITY, S.DONE, T.GO);
        Eligibility<String, S, T> ineligible = ineligible();
        assertEquals(ENTITY, eligible.entity());
        assertEquals(S.DONE, eligible.from());
        assertEquals(T.GO, eligible.transition());
        assertEquals(ENTITY, ineligible.entity());
        assertEquals(S.OPEN, ineligible.from());
        assertEquals(T.GO, ineligible.transition());
    }

    @Test
    void eligibleRefusesNullComponents() {
        assertEquals(NULL_ENTITY, assertThrows(NullPointerException.class,
                () -> new Eligibility.Eligible<String, S, T>(null, S.OPEN, T.GO)).getMessage());
        assertEquals("from is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> new Eligibility.Eligible<String, S, T>(ENTITY, null, T.GO)).getMessage());
        assertEquals(NULL_TRANSITION, assertThrows(NullPointerException.class,
                () -> new Eligibility.Eligible<String, S, T>(ENTITY, S.OPEN, null)).getMessage());
    }

    @Test
    void ineligibleRefusesNullComponents() {
        assertEquals(NULL_ENTITY, assertThrows(NullPointerException.class,
                () -> new Eligibility.Ineligible<String, S, T>(null, S.OPEN, T.GO, Reason.NEEDS_REVIEW,
                        Optional.empty(), RejectionKind.NO_TRANSITION, Optional.empty())).getMessage());
        assertEquals("from is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> new Eligibility.Ineligible<String, S, T>(ENTITY, null, T.GO, Reason.NEEDS_REVIEW,
                        Optional.empty(), RejectionKind.NO_TRANSITION, Optional.empty())).getMessage());
        assertEquals(NULL_TRANSITION, assertThrows(NullPointerException.class,
                () -> new Eligibility.Ineligible<String, S, T>(ENTITY, S.OPEN, null, Reason.NEEDS_REVIEW,
                        Optional.empty(), RejectionKind.NO_TRANSITION, Optional.empty())).getMessage());
        assertEquals("reason is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> new Eligibility.Ineligible<String, S, T>(ENTITY, S.OPEN, T.GO, null, Optional.empty(),
                        RejectionKind.NO_TRANSITION, Optional.empty())).getMessage());
        assertEquals("detail is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> new Eligibility.Ineligible<String, S, T>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW,
                        null, RejectionKind.NO_TRANSITION, Optional.empty())).getMessage());
        assertEquals(NULL_KIND, assertThrows(NullPointerException.class,
                () -> new Eligibility.Ineligible<String, S, T>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW,
                        Optional.empty(), null, Optional.empty())).getMessage());
        assertEquals("guard is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> new Eligibility.Ineligible<String, S, T>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW,
                        Optional.empty(), RejectionKind.NO_TRANSITION, null)).getMessage());
    }

    private static Eligibility.Ineligible<String, S, T> ineligible() {
        return new Eligibility.Ineligible<>(ENTITY, S.OPEN, T.GO, Reason.NEEDS_REVIEW, Optional.empty(),
                RejectionKind.NO_TRANSITION, Optional.empty());
    }
}
