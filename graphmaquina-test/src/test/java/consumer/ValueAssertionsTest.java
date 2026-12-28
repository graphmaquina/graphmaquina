package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static consumer.ReadyAt.Hour.DUSK;
import static consumer.ReadyAt.Hour.NOON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.test.ActionOutcomeAssert;
import io.github.graphmaquina.test.CheckedProperty;
import io.github.graphmaquina.test.FixedProperty;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.GuardResultAssert;
import io.github.graphmaquina.test.OutcomeAssert;
import io.github.graphmaquina.test.ViewContext;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import io.github.graphmaquina.test.internal.Checks;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Contract of {@link ActionOutcomeAssert} and {@link GuardResultAssert}, and of the {@link GraphAssertionError}
 * a failed check raises. Kind and reason are compared exactly; a null subject fails as an assertion while a
 * null expected value stays an argument error, even over a null subject; two distinct instances that render
 * alike are named by identity; a value whose {@code toString()} throws or returns null still fails as an
 * assertion; and a throwable reported as the actual value is chained as the cause.
 */
class ValueAssertionsTest {

    /** What a value prints when a test needs one on either side that prints without a failure. */
    private static final String EXPECTED = "expected";
    private static final String ACTUAL = "actual";

    private static final ViewContext ENTITY = new ViewContext(Context.ENTITY.text());
    private static final CheckedProperty IDENTITY = Property.IDENTITY::text;

    @Test
    void failedActionDoesNotSatisfyOk() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text())).isOk());
        assertEquals(Property.KIND.text(), error.property().label());
        assertEquals(Variant.OK.text(), error.expected());
        assertEquals(Variant.FAILED.text(), error.actual());
    }

    @Test
    void guardReasonIsTheConstantTheGuardGave() {
        GuardResultAssert view = GuardResultAssert.assertThat(GuardResult.reject(Reason.NOT_READY));
        assertSame(view, view.isRejected().hasReason(Reason.NOT_READY));
        assertThrows(GraphAssertionError.class, () -> view.hasReason(Reason.READY));
    }

    @Test
    void guardDetailIsComparedByValue() {
        GuardResultAssert view = GuardResultAssert.assertThat(GuardResult.reject(new ReadyAt(NOON)));
        assertSame(view, view.isRejected().hasReason(Reason.NOT_READY).hasDetail(new ReadyAt(NOON)));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasDetail(new ReadyAt(DUSK))),
                Context.GUARD_RESULT, Property.DETAIL, Optional.of(new ReadyAt(DUSK)), Optional.of(new ReadyAt(NOON)),
                "guard result: detail expected <Optional[ReadyAt[hour=DUSK]]> but was <Optional[ReadyAt[hour=NOON]]>");
    }

    @Test
    void aGuardThatGaveNoDetailHasNone() {
        assertFailure(assertThrows(GraphAssertionError.class, () -> GuardResultAssert.assertThat(
                        GuardResult.reject(Reason.NOT_READY)).hasDetail(new ReadyAt(NOON))),
                Context.GUARD_RESULT, Property.DETAIL, Optional.of(new ReadyAt(NOON)), Optional.empty(),
                "guard result: detail expected <Optional[ReadyAt[hour=NOON]]> but was <Optional.empty>");
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(GuardResult.pass()).hasDetail(new ReadyAt(NOON))),
                Context.GUARD_RESULT, Property.KIND, Variant.REJECT.text(), Variant.PASS.text());
    }

    /** Both print their name, so the message goes on to tell their enums apart. */
    @Test
    void aConstantOfAnotherEnumIsAnotherReasonWhateverItsName() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class, () -> GuardResultAssert.assertThat(
                GuardResult.reject(Reason.NOT_READY)).hasReason(Elsewhere.NOT_READY));
        assertFailure(error, Context.GUARD_RESULT, Property.REASON, Elsewhere.NOT_READY, Reason.NOT_READY);
        assertEquals("guard result: reason expected <NOT_READY> but was <NOT_READY> (different instances:"
                + " expected consumer.ValueAssertionsTest$Elsewhere@"
                + Integer.toHexString(System.identityHashCode(Elsewhere.NOT_READY)) + ", actual consumer.Reason@"
                + Integer.toHexString(System.identityHashCode(Reason.NOT_READY)) + ")", error.getMessage());
    }

    @Test
    void okActionSatisfiesOk() {
        ActionOutcomeAssert view = ActionOutcomeAssert.assertThat(ActionOutcome.ok());
        assertSame(view, view.isOk());
    }

    @Test
    void failedActionSatisfiesFailed() {
        ActionOutcomeAssert view = ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text()));
        assertSame(view, view.isFailed());
    }

    @Test
    void okActionDoesNotSatisfyFailed() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.ok()).isFailed());
        assertFailure(error, Context.ACTION_OUTCOME, Property.KIND, Variant.FAILED.text(), Variant.OK.text());
    }

    @Test
    void passGuardSatisfiesPass() {
        GuardResultAssert view = GuardResultAssert.assertThat(GuardResult.pass());
        assertSame(view, view.isPass());
    }

    @Test
    void rejectedGuardSatisfiesRejected() {
        GuardResultAssert view = GuardResultAssert.assertThat(GuardResult.reject(Reason.NOT_READY));
        assertSame(view, view.isRejected());
    }

    @Test
    void rejectedGuardDoesNotSatisfyPass() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(GuardResult.reject(Reason.NOT_READY)).isPass());
        assertFailure(error, Context.GUARD_RESULT, Property.KIND, Variant.PASS.text(), Variant.REJECT.text());
    }

    @Test
    void passGuardDoesNotSatisfyRejected() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(GuardResult.pass()).isRejected());
        assertFailure(error, Context.GUARD_RESULT, Property.KIND, Variant.REJECT.text(), Variant.PASS.text());
    }

    @Test
    void actionReasonIsComparedExactly() {
        ActionOutcomeAssert view = ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text()));
        assertSame(view, view.isFailed().hasReason(Reason.DECLINED.text()));
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text()))
                        .hasReason("approved"));
        assertFailure(error, Context.ACTION_OUTCOME, Property.REASON, "approved", Reason.DECLINED.text());
    }

    @Test
    void guardReasonMismatchReportsTheReasonProperty() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(GuardResult.reject(Reason.NOT_READY)).hasReason(Reason.READY));
        assertFailure(error, Context.GUARD_RESULT, Property.REASON, Reason.READY, Reason.NOT_READY);
    }

    @Test
    void okActionHasNoReasonSoItFailsOnKind() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.ok()).hasReason(Reason.DECLINED.text()));
        assertFailure(error, Context.ACTION_OUTCOME, Property.KIND, Variant.FAILED.text(), Variant.OK.text());
    }

    @Test
    void passGuardHasNoReasonSoItFailsOnKind() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(GuardResult.pass()).hasReason(Reason.NOT_READY));
        assertFailure(error, Context.GUARD_RESULT, Property.KIND, Variant.REJECT.text(), Variant.PASS.text());
    }

    @Test
    void sameComparesByReferenceNotByValue() {
        ActionOutcome first = ActionOutcome.failed(Reason.DECLINED.text());
        ActionOutcome second = ActionOutcome.failed(Reason.DECLINED.text());
        assertEquals(first, second);
        assertNotSame(first, second);
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.same(ENTITY, IDENTITY, first, second));
        assertEquals(Context.ENTITY.text(), error.context().value());
        assertEquals(Property.IDENTITY.text(), error.property().label());
        assertSame(first, error.expected());
        assertSame(second, error.actual());
        Checks.same(ENTITY, IDENTITY, first, first);
    }

    @Test
    void failureRendersItsContextPropertyExpectedAndActual() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text())).isOk());
        assertEquals(Context.ACTION_OUTCOME.text(), error.context().value());
        assertEquals("action outcome: kind expected <Ok> but was <Failed>", error.getMessage());
    }

    @Test
    void nullActionOutcomeFailsIsOkWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(null).isOk());
        assertFailure(error, Context.ACTION_OUTCOME, Property.KIND, Variant.OK.text(), null);
    }

    @Test
    void nullActionOutcomeFailsIsFailedWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(null).isFailed());
        assertFailure(error, Context.ACTION_OUTCOME, Property.KIND, Variant.FAILED.text(), null);
    }

    @Test
    void nullActionOutcomeFailsHasReasonWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(null).hasReason(Reason.DECLINED.text()));
        assertFailure(error, Context.ACTION_OUTCOME, Property.KIND, Variant.FAILED.text(), null);
    }

    @Test
    void nullGuardResultFailsIsPassWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(null).isPass());
        assertFailure(error, Context.GUARD_RESULT, Property.KIND, Variant.PASS.text(), null);
    }

    @Test
    void nullGuardResultFailsIsRejectedWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(null).isRejected());
        assertFailure(error, Context.GUARD_RESULT, Property.KIND, Variant.REJECT.text(), null);
    }

    @Test
    void nullGuardResultFailsHasReasonWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GuardResultAssert.assertThat(null).hasReason(Reason.NOT_READY));
        assertFailure(error, Context.GUARD_RESULT, Property.KIND, Variant.REJECT.text(), null);
    }

    @Test
    void nullExpectedReasonOrDetailStaysAnArgumentError() {
        NullPointerException action = assertThrows(NullPointerException.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text())).hasReason(null));
        assertEquals(ArgumentError.NULL_REASON.message(), action.getMessage());
        NullPointerException guard = assertThrows(NullPointerException.class,
                () -> GuardResultAssert.assertThat(GuardResult.reject(Reason.NOT_READY)).hasReason(null));
        assertEquals(ArgumentError.NULL_REASON.message(), guard.getMessage());
        NullPointerException detail = assertThrows(NullPointerException.class,
                () -> GuardResultAssert.assertThat(GuardResult.reject(Reason.NOT_READY)).hasDetail(null));
        assertEquals(ArgumentError.NULL_EXPECTED.message(), detail.getMessage());
    }

    @Test
    void nullExpectedReasonBeatsANullSubject() {
        NullPointerException action = assertThrows(NullPointerException.class,
                () -> ActionOutcomeAssert.assertThat(null).hasReason(null));
        assertEquals(ArgumentError.NULL_REASON.message(), action.getMessage());
        NullPointerException guard = assertThrows(NullPointerException.class,
                () -> GuardResultAssert.assertThat(null).hasReason(null));
        assertEquals(ArgumentError.NULL_REASON.message(), guard.getMessage());
    }

    @Test
    void nullExpectedIsAnArgumentErrorInBothComparisons() {
        NullPointerException equalError = assertThrows(NullPointerException.class,
                () -> Checks.equal(ENTITY, IDENTITY, null, Reason.DECLINED.text()));
        assertEquals(ArgumentError.NULL_EXPECTED.message(), equalError.getMessage());
        NullPointerException sameError = assertThrows(NullPointerException.class,
                () -> Checks.same(ENTITY, IDENTITY, null, Reason.DECLINED.text()));
        assertEquals(ArgumentError.NULL_EXPECTED.message(), sameError.getMessage());
    }

    @Test
    void reasonsThatDifferByASingleCharacterDoNotMatch() {
        GraphAssertionError prefix = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text()))
                        .hasReason("declined "));
        assertFailure(prefix, Context.ACTION_OUTCOME, Property.REASON, "declined ", Reason.DECLINED.text());
        GraphAssertionError truncated = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text()))
                        .hasReason("decline"));
        assertFailure(truncated, Context.ACTION_OUTCOME, Property.REASON, "decline", Reason.DECLINED.text());
        GraphAssertionError casing = assertThrows(GraphAssertionError.class,
                () -> ActionOutcomeAssert.assertThat(ActionOutcome.failed(Reason.DECLINED.text()))
                        .hasReason("Declined"));
        assertFailure(casing, Context.ACTION_OUTCOME, Property.REASON, "Declined", Reason.DECLINED.text());
    }

    @Test
    void identityMismatchNamesBothInstancesInsteadOfRepeatingOneRendering() {
        ActionOutcome first = ActionOutcome.failed(Reason.DECLINED.text());
        ActionOutcome second = ActionOutcome.failed(Reason.DECLINED.text());
        assertEquals(String.valueOf(first), String.valueOf(second));
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.same(ENTITY, IDENTITY, first, second));
        String message = error.getMessage();
        assertTrue(message.startsWith("entity: identity expected <" + first + "> but was <" + second + ">"),
                message);
        assertTrue(message.contains(Integer.toHexString(System.identityHashCode(first))), message);
        assertTrue(message.contains(Integer.toHexString(System.identityHashCode(second))), message);
    }

    // --- a value that cannot be rendered, and a throwable that is the discrepancy ---------------------

    /**
     * A lazily loaded entity fails its {@code toString()} outside a session. A check over such a value that
     * fails must still report itself as an assertion, naming the instance, instead of surfacing that failure.
     */
    @Test
    void aValueWhoseToStringThrowsStillFailsAsAnAssertion() {
        Unprintable expected = new Unprintable();
        Unprintable actual = new Unprintable();
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.same(ENTITY, IDENTITY, expected, actual));
        assertEquals(Context.ENTITY.text(), error.context().value());
        assertEquals(Property.IDENTITY.text(), error.property().label());
        assertSame(expected, error.expected());
        assertSame(actual, error.actual());
        String message = error.getMessage();
        assertTrue(message.contains(Unprintable.class.getName() + "@"
                + Integer.toHexString(System.identityHashCode(expected))), message);
        assertTrue(message.contains(Unprintable.class.getName() + "@"
                + Integer.toHexString(System.identityHashCode(actual))), message);
        assertTrue(message.contains("toString() threw java.lang.IllegalStateException: " + Unprintable.FAILURE),
                message);
    }

    @Test
    void aValueWhoseToStringThrowsACheckedExceptionStillFailsAsAnAssertion() {
        Rendered expected = new Rendered(() -> {
            throw ValueAssertionsTest.<RuntimeException>sneaky(new IOException("disk gone"));
        });
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.same(ENTITY, IDENTITY, expected, new Rendered(() -> ACTUAL)));
        assertSame(expected, error.expected());
        assertTrue(error.getMessage().contains("toString() threw java.io.IOException: disk gone"), error.getMessage());
    }

    @Test
    void aValueWhoseToStringThrowsAFailureThatCannotBePrintedEitherStillFailsAsAnAssertion() {
        Rendered expected = new Rendered(() -> {
            throw new UnprintableFailure();
        });
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.same(ENTITY, IDENTITY, expected, new Rendered(() -> ACTUAL)));
        assertTrue(error.getMessage().contains(Rendered.class.getName() + "@"
                + Integer.toHexString(System.identityHashCode(expected)) + " (toString() threw "
                + UnprintableFailure.class.getName() + ")"), error.getMessage());
    }

    @Test
    void aValueWhoseToStringIsInterruptedStillFailsAsAnAssertionAndKeepsTheInterrupt() {
        Rendered expected = new Rendered(() -> {
            if (Thread.interrupted()) {
                throw anInterrupt();
            }
            return EXPECTED;
        });
        Thread.currentThread().interrupt();
        GraphAssertionError error;
        boolean interrupted;
        try {
            error = assertThrows(GraphAssertionError.class,
                    () -> Checks.same(ENTITY, IDENTITY, expected, new Rendered(() -> ACTUAL)));
        } finally {
            interrupted = Thread.interrupted();
        }
        assertTrue(error.getMessage().contains("toString() threw java.lang.InterruptedException: interrupted"),
                error.getMessage());
        assertTrue(interrupted, "the thread lost its interrupt");
    }

    @Test
    void aFailureWhosePrintingIsInterruptedStillFailsAsAnAssertionAndKeepsTheInterrupt() {
        Rendered expected = new Rendered(() -> {
            throw new InterruptedFailure();
        });
        GraphAssertionError error;
        boolean interrupted;
        try {
            error = assertThrows(GraphAssertionError.class,
                    () -> Checks.same(ENTITY, IDENTITY, expected, new Rendered(() -> ACTUAL)));
        } finally {
            interrupted = Thread.interrupted();
        }
        assertTrue(error.getMessage().contains("(toString() threw " + InterruptedFailure.class.getName() + ")"),
                error.getMessage());
        assertTrue(interrupted, "the thread lost its interrupt");
    }

    /**
     * {@code String.valueOf(value)} is null when {@code value.toString()} returns null, so a rendering that
     * trusted it threw a {@link NullPointerException} while it compared the two renderings of a failed check.
     */
    @Test
    void aValueWhoseToStringReturnsNullStillFailsAsAnAssertion() {
        NullPrinting expected = new NullPrinting();
        NullPrinting actual = new NullPrinting();
        String printable = "text";
        GraphAssertionError both = assertThrows(GraphAssertionError.class,
                () -> Checks.same(ENTITY, IDENTITY, expected, actual));
        assertSame(expected, both.expected());
        assertSame(actual, both.actual());
        assertTrue(both.getMessage().contains(NullPrinting.shown(expected)), both.getMessage());
        assertTrue(both.getMessage().contains(NullPrinting.shown(actual)), both.getMessage());
        GraphAssertionError onlyExpected = assertThrows(GraphAssertionError.class,
                () -> Checks.same(ENTITY, IDENTITY, expected, printable));
        assertEquals("entity: identity expected <" + NullPrinting.shown(expected) + "> but was <text>",
                onlyExpected.getMessage());
        GraphAssertionError onlyActual = assertThrows(GraphAssertionError.class,
                () -> Checks.equal(ENTITY, () -> "name", printable, actual));
        assertEquals("entity: name expected <text> but was <" + NullPrinting.shown(actual) + ">",
                onlyActual.getMessage());
    }

    @Test
    void aViewFailsAsAnAssertionOverAnEntityThatCannotBeRendered() {
        Unprintable loaded = new Unprintable();
        Unprintable other = new Unprintable();
        Outcome<Unprintable, State, Id> outcome = new Outcome.Applied<>(loaded, State.NEW, Id.PREPARE,
                State.READY, List.of(), List.of());
        OutcomeAssert.assertThat(outcome).hasEntitySameAs(loaded);
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> OutcomeAssert.assertThat(outcome).hasEntitySameAs(other));
        assertEquals(Context.OUTCOME.text(), error.context().value());
        assertEquals(Property.ENTITY.text(), error.property().label());
        assertSame(other, error.expected());
        assertSame(loaded, error.actual());
    }

    /**
     * An unexpected throwable is the discrepancy, and it is also why the check failed, so it is chained as the
     * cause: a test report prints where it was thrown instead of only what it was called.
     */
    @Test
    void aThrowableReportedAsTheActualValueIsChainedAsTheCause() {
        RuntimeException thrown = deepInsideTheAction();
        GraphAssertionError error = new GraphAssertionError(ENTITY, FixedProperty.OUTCOME, Reported.NORMAL_RESULT,
                thrown);
        assertSame(thrown, error.actual());
        assertSame(thrown, error.getCause());
        StringWriter printed = new StringWriter();
        error.printStackTrace(new PrintWriter(printed));
        assertTrue(printed.toString().contains("Caused by: " + thrown), printed.toString());
        assertTrue(printed.toString().contains("deepInsideTheAction"), printed.toString());
    }

    @Test
    void anActualValueThatIsNotAThrowableChainsNoCause() {
        assertNull(new GraphAssertionError(ENTITY, IDENTITY, EXPECTED, ACTUAL).getCause());
        assertNull(new GraphAssertionError(ENTITY, IDENTITY, new IllegalStateException("only expected"), ACTUAL)
                .getCause());
        assertNull(new GraphAssertionError(ENTITY, IDENTITY, EXPECTED, null).getCause());
    }

    private static RuntimeException deepInsideTheAction() {
        return new IllegalStateException("customer.address is null");
    }

    /** An entity whose {@code toString()} returns null, which {@code String.valueOf} hands on as null. */
    private static final class NullPrinting {

        /** What a message is expected to show for one: its class and identity, and that it printed nothing. */
        static String shown(NullPrinting value) {
            return NullPrinting.class.getName() + "@" + Integer.toHexString(System.identityHashCode(value))
                    + " (toString() returned null)";
        }

        @Override
        public String toString() {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <X extends Throwable> RuntimeException sneaky(Throwable thrown) throws X {
        throw (X) thrown;
    }

    /** What a rendering throws when its thread is interrupted, for an interface that declares no exception. */
    private static RuntimeException anInterrupt() {
        return ValueAssertionsTest.<RuntimeException>sneaky(new InterruptedException("interrupted"));
    }

    /** A value that renders as its supplier answers or throws. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Rendered {

        private final Supplier<String> text;

        @Override
        public String toString() {
            return text.get();
        }
    }

    /** A failure whose own rendering fails, since its message cannot be read. */
    private static final class UnprintableFailure extends RuntimeException {

        @Override
        public String getMessage() {
            throw new IllegalStateException(Reason.MESSAGE_UNREADABLE.text());
        }
    }

    /** A failure whose own rendering is interrupted. */
    private static final class InterruptedFailure extends RuntimeException {

        @Override
        public String toString() {
            throw anInterrupt();
        }
    }

    /** An enum with a constant that has the name of one of {@link Reason}. */
    private enum Elsewhere implements RejectionReason { NOT_READY }

    /** An entity whose rendering fails, as a persistence proxy's does once its session is gone. */
    private static final class Unprintable {

        static final String FAILURE = "could not initialize proxy - no Session";

        @Override
        public String toString() {
            throw new IllegalStateException(FAILURE);
        }
    }
}
