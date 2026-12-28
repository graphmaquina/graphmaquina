package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.Billing.BOOKINGS;
import static io.github.graphmaquina.fixtures.Billing.PAYMENTS;
import static io.github.graphmaquina.fixtures.Billing.RISKS;
import static io.github.graphmaquina.fixtures.RecordTexts.described;
import static io.github.graphmaquina.fixtures.SharedTexts.DEPOSIT_PAID_RESERVED;
import static io.github.graphmaquina.fixtures.SharedTexts.NOT_HELD_BY_A_BOOKING;
import static io.github.graphmaquina.fixtures.SharedTexts.NOT_HELD_IN_HOLDING;
import static io.github.graphmaquina.runtime.GivenReasons.BOOKING_ROW_LOCKED;
import static io.github.graphmaquina.runtime.GivenReasons.LEDGER_DOWN;
import static io.github.graphmaquina.runtime.GivenReasons.LOOKUP_BROKEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.AmbiguousIdentityException;
import io.github.graphmaquina.error.AmbiguousParentException;
import io.github.graphmaquina.error.CascadeException;
import io.github.graphmaquina.error.ReentrantTransitionException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UninitializedStateException;
import io.github.graphmaquina.fixtures.Billing;
import io.github.graphmaquina.fixtures.Billing.Booking;
import io.github.graphmaquina.fixtures.Billing.BookingStatus;
import io.github.graphmaquina.fixtures.Billing.BookingTransition;
import io.github.graphmaquina.fixtures.Billing.Payment;
import io.github.graphmaquina.fixtures.Billing.PaymentStatus;
import io.github.graphmaquina.fixtures.Billing.PaymentTransition;
import io.github.graphmaquina.fixtures.Billing.RiskStatus;
import io.github.graphmaquina.fixtures.Billing.RiskTransition;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.fixtures.LogMark;
import io.github.graphmaquina.name.ActionName;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * The binding check that runs before a child's edge is looked up, and the exits reserved to a binding. A child whose
 * parent is in the bound node, or leaving it, steps as usual; one whose parent is elsewhere is rejected as DETACHED,
 * and one with no parent is a free machine. Two active parents, a lookup that breaks its contract or throws, and a
 * parent that cannot be read abort the call: in RESOLVE at the root, in ACTION and poisoning inside a cascade or an
 * exit. Under COLLECT, a parent or a child that cannot be read stops the cascade at once, while the abort of a lookup
 * that throws is collected. A parent that leaves one bound node for another that binds the same child holds it in the
 * node it enters. An identifier that a binding maps as an exit is refused from the bound node as RESERVED_EXIT.
 */
class SubmachineBindingTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        LEDGER_SETTLES_A_PAYMENT_OR_HOLDS_A_BOOKING("a ledger settles a payment or holds a booking"),
        SETTLEMENT_CLOSES_OR_FAILS("a settlement closes or fails"),
        HOLD_CLOSES_OR_FAILS("a hold closes or fails"),
        CHECK_IS_READ("a check is read"),
        CHECK_IS_SIGNED("a check is signed"),
        FIRST_REVIEW_IS_ESCALATED_OR_DECIDED("a first review is escalated or decided"),
        SECOND_REVIEW_IS_DECIDED("a second review is decided");

        private final String text;
    }

    /** States of a ledger: it settles a payment or holds a booking, then closes or fails. */
    enum LedgerStatus { OPEN, SETTLING, HOLDING, CLOSED, FAILED }

    /** Identifiers of the ledger machine. */
    enum LedgerTransition { SETTLE, HOLD, CLOSE, FAIL }

    static final MachineKey<Ledger, LedgerStatus, LedgerTransition> LEDGERS =
            MachineKey.of(Ledger.class, LedgerStatus.class, LedgerTransition.class);

    /** A second parent of payments, which also holds bookings as its own children. */
    static final class Ledger {

        @Getter(AccessLevel.PACKAGE)
        private final String id;
        @Getter(AccessLevel.PACKAGE)
        private LedgerStatus status;
        private Optional<Payment> settlement = Optional.empty();
        private Optional<Booking> held = Optional.empty();

        /** Identified by its number, which the id writes after {@code l}. */
        Ledger(int number, LedgerStatus status) {
            this.id = "l" + number;
            this.status = status;
        }

        void setStatus(LedgerStatus status) { this.status = status; }

        @Override
        public String toString() { return "Ledger#" + id; }
    }

    /** Stages of a claim: two reviews, each holding the claim's check, then a decision. */
    enum ClaimStage { FIRST_REVIEW, SECOND_REVIEW, DECIDED }

    /** Identifiers of the claim machine; each decision is the exit of a review. */
    enum ClaimStep { ESCALATE, FIRST_DECIDED, SECOND_DECIDED }

    /** States of the check a review holds, a second state of the claim itself. */
    enum ReviewCheck { PENDING, READING, SIGNED }

    /** Identifiers of the check machine. */
    enum CheckStep { READ, SIGN }

    static final MachineKey<Claim, ClaimStage, ClaimStep> CLAIMS =
            MachineKey.of(Claim.class, ClaimStage.class, ClaimStep.class);
    static final MachineKey<Claim, ReviewCheck, CheckStep> CHECKS =
            MachineKey.of(Claim.class, ReviewCheck.class, CheckStep.class);

    /** A claim governed by two machines: its stage, and the check of its current review. */
    @Getter(AccessLevel.PACKAGE)
    @AllArgsConstructor(access = AccessLevel.PACKAGE)
    static final class Claim {

        private ClaimStage stage;
        private ReviewCheck check;

        void setStage(ClaimStage stage) { this.stage = stage; }

        void setCheck(ReviewCheck check) { this.check = check; }

        @Override
        public String toString() { return "Claim"; }
    }

    private final Billing billing = new Billing();
    private final List<Ledger> ledgers = new ArrayList<>();

    /** Payments settle on {@code SETTLING} and bookings are held on {@code HOLDING}; the lookups search the ledgers. */
    private GraphDefinition<Ledger, LedgerStatus, LedgerTransition> ledgerGraph() {
        return StateGraph.define(LEDGERS)
                .initial(LedgerStatus.OPEN).terminal(LedgerStatus.CLOSED).terminal(LedgerStatus.FAILED)
                .statePolicy(LedgerStatus.OPEN, Reason.LEDGER_SETTLES_A_PAYMENT_OR_HOLDS_A_BOOKING)
                .statePolicy(LedgerStatus.SETTLING, Reason.SETTLEMENT_CLOSES_OR_FAILS)
                .statePolicy(LedgerStatus.HOLDING, Reason.HOLD_CLOSES_OR_FAILS)
                .transition(LedgerTransition.SETTLE, LedgerStatus.OPEN, LedgerStatus.SETTLING).endTransition()
                .transition(LedgerTransition.HOLD, LedgerStatus.OPEN, LedgerStatus.HOLDING).endTransition()
                .transition(LedgerTransition.CLOSE, LedgerStatus.SETTLING, LedgerStatus.CLOSED).endTransition()
                .transition(LedgerTransition.FAIL, LedgerStatus.SETTLING, LedgerStatus.FAILED).endTransition()
                .transition(LedgerTransition.CLOSE, LedgerStatus.HOLDING, LedgerStatus.CLOSED).endTransition()
                .transition(LedgerTransition.FAIL, LedgerStatus.HOLDING, LedgerStatus.FAILED).endTransition()
                .submachine(LedgerStatus.SETTLING, billing.payments, (Ledger ledger) -> ledger.settlement,
                        (Payment payment) -> ledgers.stream()
                                .filter((Ledger ledger) -> ledger.settlement.equals(Optional.of(payment))).findFirst())
                    .exit(PaymentStatus.CAPTURED, LedgerTransition.CLOSE)
                    .exit(PaymentStatus.DECLINED, LedgerTransition.FAIL)
                    .exit(PaymentStatus.VOIDED, LedgerTransition.FAIL)
                    .endSubmachine()
                .submachine(LedgerStatus.HOLDING, billing.bookings, (Ledger ledger) -> ledger.held,
                        (Booking booking) -> ledgers.stream()
                                .filter((Ledger ledger) -> ledger.held.equals(Optional.of(booking))).findFirst())
                    .exit(BookingStatus.CONFIRMED, LedgerTransition.CLOSE)
                    .exit(BookingStatus.CANCELLED, LedgerTransition.FAIL)
                    .endSubmachine()
                .build();
    }

    /** The billing machines plus the ledger machine, built after them. */
    private MachineRegistry registryWithLedgers() {
        return MachineRegistry.builder().add(billing.bookingMachine()).add(billing.paymentMachine())
                .add(StateMachines.from(ledgerGraph()).state(Ledger::status, Ledger::setStatus).identity(Ledger::id))
                .build();
    }

    private static <T> T single(List<T> values) {
        assertEquals(1, values.size(), values.toString());
        return values.get(0);
    }

    @Test
    void aChildWhoseParentIsInTheNodeSteps() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Payment, PaymentStatus, PaymentTransition> outcome =
                    registry.of(PAYMENTS).execute(deposit, PaymentTransition.HOLD);
            assertEquals(OutcomeCode.APPLIED, outcome.code());
            assertEquals(List.of("Payment#d1:AUTHORIZING-HOLD>HELD@0"), described(outcome.records()));
            assertEquals(PaymentStatus.HELD, deposit.status());
            assertEquals(BookingStatus.DEPOSIT, booking.status());
        }
    }

    /** One payment is both deposit and balance: the binding of the node the booking is in holds it. */
    @Test
    void theBindingOfTheNodeTheParentIsInIsTheActiveOne() {
        Payment payment = new Payment(11, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.BALANCE).attachDeposit(payment).attachBalance(payment);
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Payment, PaymentStatus, PaymentTransition> outcome =
                    registry.of(PAYMENTS).execute(payment, PaymentTransition.HOLD);
            assertEquals(OutcomeCode.APPLIED, outcome.code());
            assertEquals(PaymentStatus.HELD, payment.status());
        }
    }

    /**
     * One payment is both deposit and balance, and capturing it runs the exit DEPOSIT_PAID into BALANCE. Entering
     * BALANCE restarts the payment, and the exit's action authorizes it again: while the booking leaves DEPOSIT for
     * BALANCE, the binding of BALANCE, the node it enters, holds the payment, not both.
     */
    @Test
    void anExitIntoANodeBindingTheSameChildHoldsItInTheNodeItEnters() {
        Payment payment = new Payment(11, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(payment).attachBalance(payment);
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            ctx.cascade(PAYMENTS, payment, PaymentTransition.HOLD);
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Payment, PaymentStatus, PaymentTransition> outcome =
                    registry.of(PAYMENTS).execute(payment, PaymentTransition.CAPTURE);
            assertEquals(OutcomeCode.APPLIED, outcome.code());
            assertEquals(List.of("Payment#d11:AUTHORIZING-CAPTURE>CAPTURED@0",
                    "Booking#b1:DEPOSIT-DEPOSIT_PAID>BALANCE@1", "Payment#d11:AUTHORIZING-HOLD>HELD@2"),
                    described(outcome.records()));
            assertEquals(BookingStatus.BALANCE, booking.status());
            assertEquals(PaymentStatus.HELD, payment.status());
        }
    }

    /**
     * A claim's two reviews bind the same check of the claim itself. Escalating from the first review to the second
     * restarts the check, and the escalation's action reads it again: the binding of the second review holds it.
     */
    @Test
    void anOwnEdgeBetweenTwoNodesBindingTheSameChildHoldsItInTheNodeItEnters() {
        Claim claim = new Claim(ClaimStage.FIRST_REVIEW, ReviewCheck.READING);
        GraphDefinition<Claim, ReviewCheck, CheckStep> checks = StateGraph.define(CHECKS)
                .initial(ReviewCheck.PENDING).terminal(ReviewCheck.SIGNED)
                .statePolicy(ReviewCheck.PENDING, Reason.CHECK_IS_READ)
                .statePolicy(ReviewCheck.READING, Reason.CHECK_IS_SIGNED)
                .transition(CheckStep.READ, ReviewCheck.PENDING, ReviewCheck.READING).endTransition()
                .transition(CheckStep.SIGN, ReviewCheck.READING, ReviewCheck.SIGNED).endTransition()
                .build();
        GraphDefinition<Claim, ClaimStage, ClaimStep> claims = StateGraph.define(CLAIMS)
                .initial(ClaimStage.FIRST_REVIEW).terminal(ClaimStage.DECIDED)
                .statePolicy(ClaimStage.FIRST_REVIEW, Reason.FIRST_REVIEW_IS_ESCALATED_OR_DECIDED)
                .statePolicy(ClaimStage.SECOND_REVIEW, Reason.SECOND_REVIEW_IS_DECIDED)
                .transition(ClaimStep.ESCALATE, ClaimStage.FIRST_REVIEW, ClaimStage.SECOND_REVIEW)
                    .action(new ActionName("Escalate"), (TransitionContext<Claim, ClaimStage, ClaimStep> ctx) -> {
                        ctx.cascade(CHECKS, ctx.entity(), CheckStep.READ);
                        return ActionOutcome.ok();
                    }).endTransition()
                .transition(ClaimStep.FIRST_DECIDED, ClaimStage.FIRST_REVIEW, ClaimStage.DECIDED).endTransition()
                .transition(ClaimStep.SECOND_DECIDED, ClaimStage.SECOND_REVIEW, ClaimStage.DECIDED).endTransition()
                .submachine(ClaimStage.FIRST_REVIEW, checks).exit(ReviewCheck.SIGNED, ClaimStep.FIRST_DECIDED)
                    .endSubmachine()
                .submachine(ClaimStage.SECOND_REVIEW, checks).exit(ReviewCheck.SIGNED, ClaimStep.SECOND_DECIDED)
                    .endSubmachine()
                .build();
        Function<Claim, String> identity = (Claim value) -> "c1";
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(claims).state(Claim::stage, Claim::setStage).identity(identity))
                .add(StateMachines.from(checks).state(Claim::check, Claim::setCheck).identity(identity))
                .build()) {
            Outcome<Claim, ClaimStage, ClaimStep> outcome = registry.of(CLAIMS).execute(claim, ClaimStep.ESCALATE);
            assertEquals(OutcomeCode.APPLIED, outcome.code());
            assertEquals(List.of("Claim:FIRST_REVIEW-ESCALATE>SECOND_REVIEW@0", "Claim:PENDING-READ>READING@1"),
                    described(outcome.records()));
            assertEquals(ClaimStage.SECOND_REVIEW, claim.stage());
            assertEquals(ReviewCheck.READING, claim.check());
        }
    }

    /**
     * Leaving still holds for another parent: the booking leaves DEPOSIT by CANCEL while the ledger settles the same
     * payment in SETTLING, and the action that cascades into the payment finds two parents.
     */
    @Test
    void aParentLeavingItsNodeAndAnotherParentInItsNodeAreAmbiguous() {
        Payment payment = new Payment(11, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(payment);
        Ledger ledger = new Ledger(1, LedgerStatus.SETTLING);
        ledger.settlement = Optional.of(payment);
        ledgers.add(ledger);
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            ctx.cascade(PAYMENTS, payment, PaymentTransition.HOLD);
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = registryWithLedgers()) {
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(BOOKINGS).execute(booking, BookingTransition.CANCEL));
            assertEquals(CallPhase.ACTION, error.phase());
            AmbiguousParentException cause = assertInstanceOf(AmbiguousParentException.class, error.getCause());
            assertEquals(List.of(BOOKINGS, LEDGERS), cause.parents());
            assertEquals(List.of(BookingStatus.DEPOSIT, LedgerStatus.SETTLING), cause.nodes());
            assertEquals(BookingStatus.DEPOSIT, booking.status());
            assertEquals(PaymentStatus.AUTHORIZING, payment.status());
        }
    }

    /**
     * The payment is both deposit and balance, and the exit DEPOSIT_PAID takes the booking from one node to the other;
     * its action has a ledger settle the payment too, then cascades into it. The two parents are ambiguous, and the
     * booking holds the payment in BALANCE, the node it enters, not in the one it leaves.
     */
    @Test
    void aParentBetweenTwoNodesOfTheSameChildIsAmbiguousInTheNodeItEnters() {
        Payment payment = new Payment(11, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(payment).attachBalance(payment);
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            Ledger ledger = new Ledger(1, LedgerStatus.SETTLING);
            ledger.settlement = Optional.of(payment);
            ledgers.add(ledger);
            ctx.cascade(PAYMENTS, payment, PaymentTransition.HOLD);
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = registryWithLedgers()) {
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(PAYMENTS).execute(payment, PaymentTransition.CAPTURE));
            AmbiguousParentException cause = assertInstanceOf(AmbiguousParentException.class, error.getCause());
            assertEquals(List.of(BOOKINGS, LEDGERS), cause.parents());
            assertEquals(List.of(BookingStatus.BALANCE, LedgerStatus.SETTLING), cause.nodes());
        }
    }

    /** No binding finds a parent: the child is a free machine. */
    @Test
    void aFreeChildStepsAsAnyMachine() {
        Payment payment = new Payment(11, PaymentStatus.AUTHORIZING);
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Payment, PaymentStatus, PaymentTransition> outcome =
                    registry.of(PAYMENTS).execute(payment, PaymentTransition.CAPTURE);
            assertEquals(OutcomeCode.APPLIED, outcome.code());
            assertEquals(PaymentStatus.CAPTURED, payment.status());
            assertEquals(List.of("Payment#d11:AUTHORIZING-CAPTURE>CAPTURED@0"), billing.paymentActions.calls);
        }
    }

    /**
     * Both bindings find the booking through the payment, and neither holds it: the reason names both nodes, in
     * binding order. Nothing runs and nothing is written.
     */
    @Test
    void aChildWhoseParentIsElsewhereIsRejectedAsDetached() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.REQUESTED).attachDeposit(deposit);
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Payment, PaymentStatus, PaymentTransition> outcome =
                    registry.of(PAYMENTS).execute(deposit, PaymentTransition.CAPTURE);
            Outcome.Rejected<Payment, PaymentStatus, PaymentTransition> rejected = outcome.asRejected().orElseThrow();
            assertEquals(RejectionKind.DETACHED, rejected.kind());
            assertEquals(OutcomeCode.DETACHED, outcome.code());
            assertEquals(Optional.of(NOT_HELD_BY_A_BOOKING), outcome.explanation());
            assertEquals(Optional.empty(), rejected.guard());
            assertEquals(PaymentStatus.AUTHORIZING, outcome.from());
            assertEquals(List.of(), billing.paymentActions.calls);
            assertEquals(List.of(), billing.hooks);
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
            assertEquals(BookingStatus.REQUESTED, booking.status());
        }
    }

    /** The check comes before the edge is looked up: a detached child is not told that the edge is missing. */
    @Test
    void aDetachedChildIsRefusedBeforeItsEdgeIsLookedUp() {
        Payment deposit = new Payment(1, PaymentStatus.CAPTURED);
        new Booking(1, BookingStatus.REQUESTED).attachDeposit(deposit);
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Payment, PaymentStatus, PaymentTransition> outcome =
                    registry.of(PAYMENTS).execute(deposit, PaymentTransition.HOLD);
            assertEquals(OutcomeCode.DETACHED, outcome.code());
        }
    }

    /** The booking is in DEPOSIT but its deposit is another payment, so it holds this one under no binding. */
    @Test
    void aParentWhoseChildOfAnswersAnotherChildDoesNotHoldIt() {
        Payment stale = new Payment(1, PaymentStatus.AUTHORIZING);
        Payment current = new Payment(2, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(stale).attachDeposit(current);
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Payment, PaymentStatus, PaymentTransition> outcome =
                    registry.of(PAYMENTS).execute(stale, PaymentTransition.HOLD);
            assertEquals(OutcomeCode.DETACHED, outcome.code());
            assertEquals(Optional.of(NOT_HELD_BY_A_BOOKING), outcome.explanation());
            assertEquals(PaymentStatus.AUTHORIZING, stale.status());
        }
    }

    /** During the action of an edge that leaves the node, the binding still holds: the action may move the child. */
    @Test
    void aParentLeavingTheNodeStillHoldsItsChild() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            ctx.cascade(PAYMENTS, deposit, PaymentTransition.HOLD);
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Booking, BookingStatus, BookingTransition> outcome =
                    registry.of(BOOKINGS).execute(booking, BookingTransition.CANCEL);
            assertEquals(OutcomeCode.APPLIED, outcome.code());
            assertEquals(List.of("Booking#b1:DEPOSIT-CANCEL>CANCELLED@0", "Payment#d1:AUTHORIZING-HOLD>HELD@1"),
                    described(outcome.records()));
            assertEquals(BookingStatus.CANCELLED, booking.status());
            assertEquals(PaymentStatus.HELD, deposit.status());
        }
    }

    /**
     * A detached child inside a cascade aborts like any nested rejection, and the abort poisons the transaction: the
     * action that cascaded catches it and returns ok, and the root still throws that very abort.
     */
    @Test
    void aDetachedChildInsideACascadeAbortsTheCall() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking owner = new Booking(1, BookingStatus.REQUESTED).attachDeposit(deposit);
        Booking booking = new Booking(2, BookingStatus.REQUESTED);
        List<RuntimeException> caught = new ArrayList<>();
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            try {
                ctx.cascade(PAYMENTS, deposit, PaymentTransition.CAPTURE);
            } catch (TransitionAbortedException e) {
                caught.add(e);
            }
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Booking, BookingStatus, BookingTransition> bookings = registry.of(BOOKINGS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> bookings.execute(booking, BookingTransition.CANCEL));
            assertSame(single(caught), error);
            assertEquals(CallPhase.ACTION, error.phase());
            assertEquals(StatesWritten.NONE, error.statesWritten());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -CAPTURE-> ?: rejected inside a"
                    + " cascade by detached sub-machine: no parent holds it in DEPOSIT or BALANCE"
                    + " [route Booking/BookingStatus#b2]", error.getMessage());
            assertEquals(List.of(), billing.paymentActions.calls);
            assertEquals(BookingStatus.REQUESTED, booking.status());
            assertEquals(BookingStatus.REQUESTED, owner.status());
        }
    }

    /**
     * Review Focus #3: a cascade earlier in the call moved the parent out of the node. The check reads the parent's
     * pending state, not its getter, which still says DEPOSIT, so the child is detached and the call aborts.
     */
    @Test
    void aCascadeThatMovedTheParentOutOfTheNodeDetachesTheChild() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking owner = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        Booking booking = new Booking(2, BookingStatus.REQUESTED);
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            if (ctx.entity() == booking) {
                ctx.cascade(BOOKINGS, owner, BookingTransition.CANCEL);
                ctx.cascade(PAYMENTS, deposit, PaymentTransition.HOLD);
            }
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Booking, BookingStatus, BookingTransition> bookings = registry.of(BOOKINGS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> bookings.execute(booking, BookingTransition.CANCEL));
            assertEquals(CallPhase.ACTION, error.phase());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -HOLD-> ?: rejected inside a cascade"
                    + " by detached sub-machine: no parent holds it in DEPOSIT or BALANCE"
                    + " [route Booking/BookingStatus#b2]", error.getMessage());
            assertEquals(BookingStatus.DEPOSIT, owner.status());
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
        }
    }

    /** A binding's exits leave the node only when its sub-machine ends: requested from the node, they are refused. */
    @Test
    void anExitIsReservedFromItsNode() {
        Booking deposit = new Booking(1, BookingStatus.DEPOSIT)
                .attachDeposit(new Payment(1, PaymentStatus.AUTHORIZING));
        Booking balance = new Booking(2, BookingStatus.BALANCE)
                .attachBalance(new Payment(2, PaymentStatus.AUTHORIZING));
        try (MachineRegistry registry = billing.registry()) {
            Outcome<Booking, BookingStatus, BookingTransition> paid =
                    registry.of(BOOKINGS).execute(deposit, BookingTransition.DEPOSIT_PAID);
            Outcome.Rejected<Booking, BookingStatus, BookingTransition> rejected = paid.asRejected().orElseThrow();
            assertEquals(RejectionKind.RESERVED_EXIT, rejected.kind());
            assertEquals(OutcomeCode.RESERVED_EXIT, paid.code());
            assertEquals(Optional.of(DEPOSIT_PAID_RESERVED), paid.explanation());
            assertEquals(Optional.empty(), rejected.guard());
            Outcome<Booking, BookingStatus, BookingTransition> failed =
                    registry.of(BOOKINGS).execute(balance, BookingTransition.PAYMENT_FAILED);
            assertEquals(Optional.of("PAYMENT_FAILED leaves BALANCE only when its sub-machine ends"),
                    failed.explanation());
            assertEquals(List.of(), billing.hooks);
            assertEquals(BookingStatus.DEPOSIT, deposit.status());
            assertEquals(BookingStatus.BALANCE, balance.status());
        }
    }

    @Test
    void aReservedExitInsideACascadeAbortsTheCall() {
        Booking owner = new Booking(1, BookingStatus.DEPOSIT)
                .attachDeposit(new Payment(1, PaymentStatus.AUTHORIZING));
        Booking booking = new Booking(2, BookingStatus.REQUESTED);
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            ctx.cascade(BOOKINGS, owner, BookingTransition.DEPOSIT_PAID);
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Booking, BookingStatus, BookingTransition> bookings = registry.of(BOOKINGS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> bookings.execute(booking, BookingTransition.CANCEL));
            assertEquals(CallPhase.ACTION, error.phase());
            assertEquals("transition aborted in Booking/BookingStatus DEPOSIT -DEPOSIT_PAID-> BALANCE: rejected"
                    + " inside a cascade by reserved exit: DEPOSIT_PAID leaves DEPOSIT only when its sub-machine ends"
                    + " [route Booking/BookingStatus#b2]", error.getMessage());
            assertEquals(BookingStatus.DEPOSIT, owner.status());
        }
    }

    /**
     * The risk check binds AUTHORIZING and maps its terminals to HOLD and DECLINE: both are reserved from AUTHORIZING
     * only, so DECLINE from HELD runs.
     */
    @Test
    void anExitIdentifierIsReservedOnlyFromItsNode() {
        Billing risky = Billing.withRiskCheck();
        Payment authorizing = new Payment(11, PaymentStatus.AUTHORIZING);
        Payment held = new Payment(12, PaymentStatus.HELD);
        try (MachineRegistry registry = risky.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            Outcome<Payment, PaymentStatus, PaymentTransition> hold =
                    payments.execute(authorizing, PaymentTransition.HOLD);
            assertEquals(OutcomeCode.RESERVED_EXIT, hold.code());
            assertEquals(Optional.of("HOLD leaves AUTHORIZING only when its sub-machine ends"), hold.explanation());
            Outcome<Payment, PaymentStatus, PaymentTransition> decline =
                    payments.execute(held, PaymentTransition.DECLINE);
            assertEquals(OutcomeCode.APPLIED, decline.code());
            assertEquals(PaymentStatus.AUTHORIZING, authorizing.status());
            assertEquals(PaymentStatus.DECLINED, held.status());
        }
    }

    /** The payment is the booking's deposit and the ledger's settlement, and both are in their bound nodes. */
    @Test
    void twoActiveParentsAreAmbiguous() {
        Payment payment = new Payment(11, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(payment);
        Ledger ledger = new Ledger(1, LedgerStatus.SETTLING);
        ledger.settlement = Optional.of(payment);
        ledgers.add(ledger);
        try (MachineRegistry registry = registryWithLedgers()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(payment, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            AmbiguousParentException cause = assertInstanceOf(AmbiguousParentException.class, error.getCause());
            assertEquals(PAYMENTS, cause.child());
            assertEquals(List.of(BOOKINGS, LEDGERS), cause.parents());
            assertEquals(List.of(BookingStatus.DEPOSIT, LedgerStatus.SETTLING), cause.nodes());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -HOLD-> ?: Payment/PaymentStatus is"
                    + " bound to two active parents: Booking/BookingStatus in DEPOSIT and Ledger/LedgerStatus in"
                    + " SETTLING", error.getMessage());
            assertEquals(PaymentStatus.AUTHORIZING, payment.status());
        }
    }

    /** parentOf breaks its contract when it returns null instead of an Optional. */
    @Test
    void aParentOfThatReturnsNullAborts() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        billing.bookingOf = (Payment payment) -> null;
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            assertEquals(StatesWritten.NONE, error.statesWritten());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -HOLD-> ?: the parentOf of"
                    + " Booking/BookingStatus.DEPOSIT returned null", error.getMessage());
            assertEquals(Optional.empty(), Optional.ofNullable(error.getCause()));
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
        }
    }

    /** What parentOf throws is the cause, unwrapped from CompletionException. */
    @Test
    void aParentOfThatThrowsAbortsWithWhatItThrew() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        IllegalStateException failure = new IllegalStateException(LEDGER_DOWN);
        billing.bookingOf = (Payment payment) -> {
            throw new CompletionException(failure);
        };
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            assertSame(failure, error.getCause());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -HOLD-> ?: the parentOf of"
                    + " Booking/BookingStatus.DEPOSIT threw java.lang.IllegalStateException: the ledger is down",
                    error.getMessage());
        }
    }

    @Test
    void anErrorThatAParentOfThrowsPropagates() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        AssertionError broken = new AssertionError(LOOKUP_BROKEN);
        billing.bookingOf = (Payment payment) -> {
            throw broken;
        };
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            assertSame(broken, assertThrows(AssertionError.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD)));
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
        }
    }

    @Test
    void aChildOfThatReturnsNullDuringTheCheckAborts() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        billing.depositOf = (Booking booking) -> null;
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -HOLD-> ?: the childOf of"
                    + " Booking/BookingStatus.DEPOSIT returned null", error.getMessage());
        }
    }

    @Test
    void aChildOfThatThrowsDuringTheCheckAborts() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        IllegalStateException failure = new IllegalStateException(LEDGER_DOWN);
        billing.depositOf = (Booking booking) -> {
            throw failure;
        };
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            assertSame(failure, error.getCause());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -HOLD-> ?: the childOf of"
                    + " Booking/BookingStatus.DEPOSIT threw java.lang.IllegalStateException: the ledger is down",
                    error.getMessage());
        }
    }

    /** The lookups run inside the root, under its reentrancy marker: a transition they start is refused. */
    @Test
    void aLookupThatStartsATransitionAbortsTheCall() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            billing.bookingOf = (Payment payment) -> {
                registry.of(BOOKINGS).execute(booking, BookingTransition.CANCEL);
                return Optional.of(booking);
            };
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            assertInstanceOf(ReentrantTransitionException.class, error.getCause());
            assertEquals(BookingStatus.DEPOSIT, booking.status());
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
        }
    }

    /** The parent's state is an input: a null one is refused, as a root's or a cascaded peer's is. */
    @Test
    void aParentWithAnUninitializedStateAborts() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, null).attachDeposit(deposit);
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            UninitializedStateException cause = assertInstanceOf(UninitializedStateException.class, error.getCause());
            assertEquals("transition aborted in Payment/PaymentStatus AUTHORIZING -HOLD-> ?: checking the binding"
                    + " Booking/BookingStatus.DEPOSIT threw " + cause, error.getMessage());
        }
    }

    /**
     * Review Focus #1, an ORM-style lookup: childOf answers another instance with the identity of the payment the
     * caller passed. The call fails with AmbiguousIdentityException as the cause of its abort, never as DETACHED.
     */
    @Test
    void aChildOfThatAnswersAnotherInstanceOfTheChildIsAmbiguous() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        Payment loaded = new Payment(1, PaymentStatus.AUTHORIZING);
        billing.depositOf = (Booking booking) -> Optional.of(loaded);
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Payment, PaymentStatus, PaymentTransition> payments = registry.of(PAYMENTS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> payments.execute(deposit, PaymentTransition.HOLD));
            assertEquals(CallPhase.RESOLVE, error.phase());
            AmbiguousIdentityException cause = assertInstanceOf(AmbiguousIdentityException.class, error.getCause());
            assertSame(deposit, cause.first());
            assertSame(loaded, cause.second());
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
        }
    }

    /**
     * The booking's own action cascades into its deposit, whose parentOf answers a copy of the booking: another
     * instance with the identity of a parent already in the call. The cascade aborts in ACTION with
     * AmbiguousIdentityException as its cause, and nothing is written.
     */
    @Test
    void aParentOfThatAnswersAnotherInstanceOfAParentInTheCallIsAmbiguous() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        Booking copy = new Booking(1, BookingStatus.DEPOSIT);
        billing.bookingOf = (Payment payment) -> Optional.of(copy);
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            ctx.cascade(PAYMENTS, deposit, PaymentTransition.HOLD);
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = billing.registry()) {
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(BOOKINGS).execute(booking, BookingTransition.CANCEL));
            assertEquals(CallPhase.ACTION, error.phase());
            AmbiguousIdentityException cause = assertInstanceOf(AmbiguousIdentityException.class, error.getCause());
            assertSame(booking, cause.first());
            assertSame(copy, cause.second());
            assertEquals(BookingStatus.DEPOSIT, booking.status());
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
        }
    }

    /**
     * Inside a cascade a failed check aborts in ACTION and poisons the transaction: the action that cascaded catches
     * the abort and returns ok, and the root still throws that very abort.
     */
    @Test
    void aFailedCheckInsideACascadePoisonsTheTransaction() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.REQUESTED);
        IllegalStateException failure = new IllegalStateException(LEDGER_DOWN);
        billing.bookingOf = (Payment payment) -> {
            throw failure;
        };
        List<RuntimeException> caught = new ArrayList<>();
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            try {
                ctx.cascade(PAYMENTS, deposit, PaymentTransition.HOLD);
            } catch (TransitionAbortedException e) {
                caught.add(e);
            }
            return ActionOutcome.ok();
        };
        try (MachineRegistry registry = billing.registry()) {
            StateMachine<Booking, BookingStatus, BookingTransition> bookings = registry.of(BOOKINGS);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> bookings.execute(booking, BookingTransition.CANCEL));
            assertSame(single(caught), error);
            assertEquals(CallPhase.ACTION, error.phase());
            assertSame(failure, error.getCause());
            assertEquals(BookingStatus.REQUESTED, booking.status());
        }
    }

    /**
     * The binding check of an exit step is nested too: the cleared risk check runs the payment's exit HOLD, whose own
     * binding check asks the booking's lookup, which throws. The call aborts in ACTION and nothing is written.
     */
    @Test
    void aFailedCheckOfAnExitStepAbortsInAction() {
        Billing risky = Billing.withRiskCheck();
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        IllegalStateException failure = new IllegalStateException(LEDGER_DOWN);
        risky.bookingOf = (Payment payment) -> {
            throw failure;
        };
        try (MachineRegistry registry = risky.registry()) {
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(RISKS).execute(deposit, RiskTransition.CLEAR));
            assertEquals(CallPhase.ACTION, error.phase());
            assertSame(failure, error.getCause());
            assertEquals(PaymentStatus.AUTHORIZING, deposit.status());
            assertEquals(RiskStatus.SCORING, deposit.risk());
        }
    }

    /** The start of the message of a payment's abort for what its binding check of DEPOSIT could not read. */
    private static final String CHECKING_DEPOSIT = "transition aborted in Payment/PaymentStatus AUTHORIZING -CAPTURE->"
            + " ?: checking the binding Booking/BookingStatus.DEPOSIT threw ";

    /**
     * Runs CANCEL on a new booking whose action cascades CAPTURE over {@code first}, then over a free payment, under
     * COLLECT, and lets what the cascade throws through. Returns what the call threw, once it checked that the action
     * received that very failure, in ACTION, and that nothing was written.
     */
    private TransitionAbortedException collectThrough(MachineRegistry registry, Payment first) {
        Payment free = new Payment(12, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(2, BookingStatus.REQUESTED);
        List<RuntimeException> caught = new ArrayList<>();
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) -> {
            try {
                ctx.cascadeAll(PAYMENTS, List.of(first, free), PaymentTransition.CAPTURE, CascadePolicy.COLLECT);
            } catch (RuntimeException failure) {
                caught.add(failure);
                throw failure;
            }
            return ActionOutcome.ok();
        };
        try (registry) {
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(BOOKINGS).execute(booking, BookingTransition.CANCEL));
            assertSame(single(caught), error);
            assertEquals(CallPhase.ACTION, error.phase());
            assertEquals(BookingStatus.REQUESTED, booking.status());
            assertEquals(List.of(PaymentStatus.AUTHORIZING, PaymentStatus.AUTHORIZING),
                    List.of(first.status(), free.status()));
            return error;
        }
    }

    /**
     * A parent whose state is null is no failure of the call, as a cascaded payment's own null state is not: COLLECT
     * stops at the payment whose binding check found it, the free payment after it never runs, and the call ends in
     * the abort of that check, which carries the UninitializedStateException. At TRACE, that abort logs the one poison
     * line of the call, and no element is rolled back.
     */
    @Test
    void aParentWithAnUninitializedStateStopsCollectAtOnce() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, null).attachDeposit(deposit);
        try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            TransitionAbortedException error = collectThrough(billing.registry(), deposit);
            assertEquals(List.of(), billing.paymentActions.calls);
            assertEquals(TransitionAbortedException.class, error.getClass());
            assertInstanceOf(UninitializedStateException.class, error.getCause());
            assertTrue(error.getMessage().startsWith(CHECKING_DEPOSIT), error.getMessage());
            List<String> lines = log.records().stream().map(LogRecord::getMessage)
                    .filter((String line) -> LogMark.POISON.isIn(line) || LogMark.COLLECT_ROLLBACK.isIn(line))
                    .map((String line) -> line.substring(line.indexOf(' ') + 1)).toList();
            assertEquals(List.of("depth=1 poison error=" + error), lines);
        }
    }

    /**
     * Another instance with the identity of the payment is no failure of the call, as an ambiguous cascaded payment is
     * not: COLLECT stops at the payment whose binding check met it, and the free payment after it never runs.
     */
    @Test
    void aChildOfThatAnswersAnotherInstanceOfTheChildStopsCollectAtOnce() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        Payment loaded = new Payment(1, PaymentStatus.AUTHORIZING);
        billing.depositOf = (Booking booking) -> Optional.of(loaded);
        TransitionAbortedException error = collectThrough(billing.registry(), deposit);
        assertEquals(List.of(), billing.paymentActions.calls);
        assertEquals(TransitionAbortedException.class, error.getClass());
        AmbiguousIdentityException cause = assertInstanceOf(AmbiguousIdentityException.class, error.getCause());
        assertSame(deposit, cause.first());
        assertSame(loaded, cause.second());
        assertTrue(error.getMessage().startsWith(CHECKING_DEPOSIT), error.getMessage());
    }

    /**
     * A state getter that throws for the parent is no failure of the call either, as one that throws for a cascaded
     * payment is not: COLLECT stops at once.
     */
    @Test
    void aParentWhoseGetterThrowsStopsCollectAtOnce() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        Booking locked = new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        IllegalStateException failure = new IllegalStateException(BOOKING_ROW_LOCKED);
        MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(billing.bookings).state((Booking booking) -> {
                    if (booking == locked) {
                        throw failure;
                    }
                    return booking.status();
                }, Booking::setStatus).identity(Booking::id))
                .add(billing.paymentMachine())
                .build();
        TransitionAbortedException error = collectThrough(registry, deposit);
        assertEquals(List.of(), billing.paymentActions.calls);
        assertEquals(TransitionAbortedException.class, error.getClass());
        assertSame(failure, error.getCause());
        assertTrue(error.getMessage().startsWith(CHECKING_DEPOSIT), error.getMessage());
    }

    /**
     * A parentOf that throws is a lookup of the binding, whose failure the engine wraps as it wraps a guard's: the
     * abort of the check is a failure of the call, so COLLECT collects it and runs the free payment after it.
     */
    @Test
    void aParentOfThatThrowsInsideCollectIsCollected() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.DEPOSIT).attachDeposit(deposit);
        IllegalStateException failure = new IllegalStateException(LEDGER_DOWN);
        billing.bookingOf = (Payment payment) -> {
            if (payment == deposit) {
                throw failure;
            }
            return payment.booking();
        };
        CascadeException error = assertInstanceOf(CascadeException.class, collectThrough(billing.registry(), deposit));
        assertEquals(List.of("Payment#d12:AUTHORIZING-CAPTURE>CAPTURED@1"), billing.paymentActions.calls);
        TransitionAbortedException collected = single(error.errors());
        assertSame(failure, collected.getCause());
    }

    /**
     * The booking's watch selects BOOK, and the binding check refuses it as in a direct call: the ledger that holds
     * the booking is not in HOLDING.
     */
    @Test
    void reevaluatingADetachedChildIsRejectedAsDetached() {
        Payment awaited = new Payment(11, PaymentStatus.AUTHORIZING);
        Booking booking = new Booking(1, BookingStatus.REQUESTED).awaits(awaited);
        Ledger ledger = new Ledger(1, LedgerStatus.OPEN);
        ledger.held = Optional.of(booking);
        ledgers.add(ledger);
        try (MachineRegistry registry = registryWithLedgers()) {
            Outcome<Booking, BookingStatus, BookingTransition> outcome = registry.of(BOOKINGS).reevaluate(booking);
            assertEquals(OutcomeCode.DETACHED, outcome.code());
            assertEquals(Optional.of(BookingTransition.BOOK), outcome.requestedTransition());
            assertEquals(Optional.of(NOT_HELD_IN_HOLDING), outcome.explanation());
            assertEquals(List.of(), billing.bookingActions.calls);
            assertEquals(BookingStatus.REQUESTED, booking.status());
        }
    }
}
