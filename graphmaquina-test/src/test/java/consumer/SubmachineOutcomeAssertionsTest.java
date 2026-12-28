package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static io.github.graphmaquina.test.GraphAssertions.assertThat;
import static io.github.graphmaquina.test.GraphAssertions.captureFailure;
import static io.github.graphmaquina.test.fixtures.CallbackNames.AUDIT_HOOK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.RejectedOutcomeAssert;
import io.github.graphmaquina.test.fixtures.Checkout;
import io.github.graphmaquina.test.fixtures.Checkout.Order;
import io.github.graphmaquina.test.fixtures.Checkout.OrderChange;
import io.github.graphmaquina.test.fixtures.Checkout.OrderState;
import io.github.graphmaquina.test.fixtures.Checkout.Payment;
import io.github.graphmaquina.test.fixtures.Checkout.PaymentChange;
import io.github.graphmaquina.test.fixtures.Checkout.PaymentState;
import io.github.graphmaquina.test.fixtures.EntityId;
import org.junit.jupiter.api.Test;

/**
 * The sub-machine expectations of the outcome and failure views, over calls a real registry ran on the checkout
 * fixture: the start an outcome carries when its call enters the bound state, the starts an after-commit failure
 * carries, and the two refusals of a sub-machine, each told apart from the other kinds by the field {@code kind}.
 */
class SubmachineOutcomeAssertionsTest {

    private final Checkout checkout = new Checkout();
    private final Payment payment = new Payment(EntityId.PARCEL, PaymentState.DECLINED);
    private final Order order = new Order(EntityId.ORDER, payment);

    @Test
    void aCallThatEntersTheBoundStateCarriesTheStartOfTheChild() {
        try (MachineRegistry registry = checkout.registry()) {
            assertThat(registry.of(Checkout.ORDERS).execute(order, OrderChange.CHECKOUT)).isApplied()
                    .movedTo(OrderState.PAYING)
                    .starts().hasSize(1)
                    .forChild(Checkout.PAYMENTS, payment).single()
                    .startedAt(PaymentState.AUTHORIZING)
                    .hadPrevious(PaymentState.DECLINED)
                    .byParent(Checkout.ORDERS, order, OrderState.PAYING)
                    .atDepth(0);
            assertEquals(PaymentState.AUTHORIZING, payment.state());
        }
    }

    /** The exit is a hop of the child's call, not a start: the call that ends the child starts nothing. */
    @Test
    void aCallThatEndsTheChildCarriesItsExitAsAHopAndNoStart() {
        try (MachineRegistry registry = checkout.registry()) {
            registry.of(Checkout.ORDERS).execute(order, OrderChange.CHECKOUT);
            Outcome<Payment, PaymentState, PaymentChange> captured =
                    registry.of(Checkout.PAYMENTS).execute(payment, PaymentChange.CAPTURE);
            assertThat(captured).isApplied().movedTo(PaymentState.CAPTURED).starts().isEmpty();
            assertThat(captured).records().forEntity(Checkout.ORDERS, order).single()
                    .from(OrderState.PAYING).hasTransition(OrderChange.PAY).to(OrderState.PAID).hasDepth(1);
            assertFailure(assertThrows(GraphAssertionError.class, () -> assertThat(captured).starts().hasSize(1)),
                    Context.OUTCOME.then(Part.STARTS), Property.SIZE, 1, 0);
        }
    }

    /** A hook that throws after the commit leaves every state written, and the failure keeps the starts of the call. */
    @Test
    void anAfterCommitFailureCarriesTheStartsOfItsCall() {
        IllegalStateException down = new IllegalStateException(Reason.AUDIT_DOWN.text());
        checkout.audit = (Order audited) -> {
            throw down;
        };
        try (MachineRegistry registry = checkout.registry()) {
            assertThat(captureFailure(() -> registry.of(Checkout.ORDERS).execute(order, OrderChange.CHECKOUT)))
                    .isAfterCommit().hasHookNamed(AUDIT_HOOK).hasCauseSameAs(down)
                    .hasPhase(CallPhase.HOOK).hasStatesWritten(StatesWritten.ALL)
                    .starts().hasSize(1)
                    .forChild(Checkout.PAYMENTS, payment).single()
                    .startedAt(PaymentState.AUTHORIZING)
                    .byParent(Checkout.ORDERS, order, OrderState.PAYING);
            assertFailure(assertThrows(GraphAssertionError.class, () -> assertThat(captureFailure(
                            () -> registry.of(Checkout.ORDERS).execute(new Order(EntityId.OTHER_ORDER,
                                    new Payment(EntityId.OTHER_PARCEL, PaymentState.AUTHORIZING)),
                                    OrderChange.CHECKOUT)))
                            .isAfterCommit().starts().isEmpty()),
                    Context.AFTER_COMMIT_FAILURE.then(Part.STARTS), Property.SIZE, 0, 1);
        }
    }

    @Test
    void aChildWhoseParentLeftTheBoundStateIsDetached() {
        try (MachineRegistry registry = checkout.registry()) {
            registry.of(Checkout.ORDERS).execute(order, OrderChange.CHECKOUT);
            registry.of(Checkout.ORDERS).execute(order, OrderChange.ABANDON);
            RejectedOutcomeAssert<Payment, PaymentState, PaymentChange> view =
                    assertThat(registry.of(Checkout.PAYMENTS).execute(payment, PaymentChange.CAPTURE)).isRejected();
            assertSame(view, view.isDetached());
            view.hasExplanation("no parent holds it in PAYING");
            assertFailure(assertThrows(GraphAssertionError.class, view::isReservedExit),
                    Context.REJECTED_OUTCOME, Property.KIND, RejectionKind.RESERVED_EXIT, RejectionKind.DETACHED);
            assertFailure(assertThrows(GraphAssertionError.class, view::hasNoTransition),
                    Context.REJECTED_OUTCOME, Property.KIND, RejectionKind.NO_TRANSITION, RejectionKind.DETACHED);
            assertEquals(PaymentState.AUTHORIZING, payment.state());
        }
    }

    @Test
    void anExitRequestedOnTheParentIsAReservedExit() {
        try (MachineRegistry registry = checkout.registry()) {
            registry.of(Checkout.ORDERS).execute(order, OrderChange.CHECKOUT);
            RejectedOutcomeAssert<Order, OrderState, OrderChange> view =
                    assertThat(registry.of(Checkout.ORDERS).execute(order, OrderChange.PAY)).isRejected();
            assertSame(view, view.isReservedExit());
            view.hasExplanation("PAY leaves PAYING only when its sub-machine ends");
            assertFailure(assertThrows(GraphAssertionError.class, view::isDetached),
                    Context.REJECTED_OUTCOME, Property.KIND, RejectionKind.DETACHED, RejectionKind.RESERVED_EXIT);
            assertEquals(OrderState.PAYING, order.state());
        }
    }

    @Test
    void aRequestWithNoEdgeIsNeitherDetachedNorAReservedExit() {
        try (MachineRegistry registry = checkout.registry()) {
            RejectedOutcomeAssert<Order, OrderState, OrderChange> view =
                    assertThat(registry.of(Checkout.ORDERS).execute(order, OrderChange.PAY)).isRejected();
            view.hasNoTransition();
            assertFailure(assertThrows(GraphAssertionError.class, view::isDetached),
                    Context.REJECTED_OUTCOME, Property.KIND, RejectionKind.DETACHED, RejectionKind.NO_TRANSITION);
            assertFailure(assertThrows(GraphAssertionError.class, view::isReservedExit),
                    Context.REJECTED_OUTCOME, Property.KIND, RejectionKind.RESERVED_EXIT, RejectionKind.NO_TRANSITION);
        }
    }
}
