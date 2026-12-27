package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A timeout is declared as seconds and a nanosecond adjustment, the two fields {@link java.time.Duration} is
 * built from, so nothing is rounded on the way in. The pair is checked before the duration is built: a zero or
 * negative timeout, and a nanosecond adjustment outside 0 to 999,999,999, are reported as {@code SG511}, a pair
 * {@code Duration.ofSeconds} overflows on among them, and the longest pair a {@code Duration} holds is kept.
 */
class TypedTimeoutTest {

    @Test
    void keepsANanosecondOfTimeout() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.archive(EdgeElements.NANOSECOND_TIMEOUT)));

        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME).contains(".timeout(Duration.parse(\"PT0.000000001S\"))"),
                result.generated(FxTypes.DOCS_RUNTIME));
    }

    @Test
    void keepsTheLongestTimeoutTheDurationHolds() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.archive(EdgeElements.LONGEST_TIMEOUT)));

        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME)
                .contains(".timeout(Duration.parse(\"PT2562047788015215H30M7.999999999S\"))"),
                result.generated(FxTypes.DOCS_RUNTIME));
    }

    @Test
    void refusesATimeoutOfZero() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.archive(EdgeElements.ZERO_TIMEOUT)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG511), result.describe());
    }

    @Test
    void refusesANegativeTimeout() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.archive(EdgeElements.NEGATIVE_TIMEOUT)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG511), result.describe());
    }

    @Test
    void refusesANanosecondAdjustmentOutOfRange() {
        Compilation.Result above = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.archive(EdgeElements.TIMEOUT_WITH_A_SECOND_OF_NANOS)));

        assertFalse(above.success(), above.describe());
        assertTrue(above.hasError(DiagnosticCode.SG511), above.describe());

        Compilation.Result below = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.archive(EdgeElements.TIMEOUT_WITH_NEGATIVE_NANOS)));

        assertFalse(below.success(), below.describe());
        assertTrue(below.hasError(DiagnosticCode.SG511), below.describe());
    }

    /**
     * {@code Duration.ofSeconds} overflows only when the nanosecond adjustment moves the seconds out of the range of
     * a {@code long}, which an adjustment from 0 to 999,999,999 never does, so a pair it overflows on is refused as
     * {@code SG511} like any other adjustment out of range, before a duration is built, and nothing else is reported.
     */
    @Test
    void refusesAPairTheDurationWouldOverflowOn() {
        assertThrows(ArithmeticException.class, () -> Duration.ofSeconds(Long.MAX_VALUE, 1_000_000_000));

        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.archive(EdgeElements.OVERFLOWING_TIMEOUT)));

        assertFalse(result.success(), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG511
                + "] timeout must be a positive duration: seconds 9223372036854775807 and nanos"
                + " 1000000000 must not be negative, nanos must be at most 999999999, and the two must not both be"
                + " zero"), result.errors(), result.describe());
    }

    @Test
    void refusesATimeoutOnASynchronousAction() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.operations(EdgeElements.ONE_SECOND_TIMEOUT)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG507), result.describe());
    }
}
