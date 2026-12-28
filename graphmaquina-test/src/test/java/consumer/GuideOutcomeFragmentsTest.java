package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compiles the Java fragments of the guide's "Handle transition outcomes" page, its failed-call handler included,
 * plus the async completion callback of its "Asynchronous work and timeouts" page and the observer example of its
 * "Commit, hooks, observers and persistence" page, against the published core jar. A second test compiles every
 * fragment of the "Recover by failure kind and exception type" section of its "Actions, guards and failure routes"
 * page the same way, as a compilation unit of its own, a third one every fragment of its "Compose machines" page, a
 * fourth one every fragment of its "The call's flow" page, and a fifth one every fragment of its "Check an operation
 * before you call it" page that quotes no file of the example, over stand-ins for the shop's order, a payout and the
 * account it pays, their enums included. This test runs no generator, so the annotated declarations of the recovery and
 * composition sections compile against stand-ins shaped like what the generator and the processor emit: the
 * {@code Transition} and {@code Recovery} annotations of the recovery section, and the billing example's graph and
 * pair vocabulary, symbols and set builder, beside stand-ins for its entities, enums and hosts, for the composition
 * section; the flow section's actions, hook, handler, registry factory and trail printer compile on stand-in hosts,
 * beside stand-ins for the shop's order, its items, their enums and facades, and its restock record. The fragments
 * are cut out of those pages of {@code docs} verbatim and wrapped only by stand-in types and methods, so a renamed
 * accessor in the guide breaks this test the way it would break a reader.
 * A heading or block that cannot be found fails the test instead of compiling nothing. The pages' directory, the
 * repository and the release come from the {@code docsPath}, {@code artifactRepository} and {@code artifactVersion}
 * system properties that {@code publishedArtifactTest} sets.
 */
class GuideOutcomeFragmentsTest {

    /** The fragments that one test compiles, with the page they come from and the public class that holds them. */
    @RequiredArgsConstructor
    private enum Fragments {

        OUTCOME(GuidePage.OUTCOMES, new ClassName("GuideFragments")),
        RECOVERY(GuidePage.ACTIONS_AND_FAILURES, new ClassName("GuideRecoveryFragments")),
        COMPOSITION(GuidePage.COMPOSITION, new ClassName("GuideCompositionFragments")),
        FLOW(GuidePage.CALL_FLOW, new ClassName("GuideFlowFragments")),
        ELIGIBILITY(GuidePage.ELIGIBILITY, new ClassName("GuideEligibilityFragments"));

        private final GuidePage page;
        private final ClassName mainClass;
    }

    private static final String SECTION_HEADING = "# Handle transition outcomes";
    private static final String RECOVERY_HEADING = "## Recover by failure kind and exception type";
    private static final String COMPOSITION_HEADING = "# Compose machines";
    private static final String FLOW_HEADING = "# The call's flow";
    private static final String ELIGIBILITY_DSL_HEADING = "## Check through the DSL";
    private static final String ELIGIBILITY_ANSWER_HEADING = "## Read the answer";
    private static final String ELIGIBILITY_FAILURE_HEADING = "## When a check cannot answer";
    private static final String ELIGIBILITY_ASYNC_HEADING = "## Asynchronous guards and the deadline";
    private static final String ELIGIBILITY_GUARD_HEADING = "## Check another machine from a guard";
    /** The Java blocks of the eligibility page: the five this test compiles, and the eight GuideCopiesTest reads. */
    private static final int ELIGIBILITY_BLOCKS = 13;
    private static final String FUTURE_PREFIX =
            "CompletableFuture<Outcome<Ticket, TicketState, TicketTransition>> pending =";
    private static final String OBSERVER_PREFIX =
            "TicketMachines machines = TicketMachinesRuntime.builder(new TicketActions())";

    private static final String HEADER = """
            import io.github.graphmaquina.api.CallFailure;
            import io.github.graphmaquina.api.MachineCall;
            import io.github.graphmaquina.api.MachineObserver;
            import io.github.graphmaquina.api.Outcome;
            import io.github.graphmaquina.api.OutcomeCode;
            import io.github.graphmaquina.api.OutcomeStatus;
            import io.github.graphmaquina.api.RejectionReason;
            import io.github.graphmaquina.error.CallFailedException;
            import io.github.graphmaquina.name.GuardName;
            import io.github.graphmaquina.symbol.GuardSymbol;
            import java.time.Duration;
            import java.util.Optional;
            import java.util.concurrent.CompletableFuture;

            /** Every outcome fragment of docs/outcomes.md, extracted verbatim, compiled against core. */
            public final class GuideFragments {
                private GuideFragments() { }

                enum TicketState { OPEN, REVIEW, DONE, FAILED }
                enum TicketTransition { SUBMIT, APPROVE, DECLINE, RETOUCH, REJECT, AUTO_APPROVE }
                enum TicketRefusal implements RejectionReason { NO_TITLE }
                static final class Ticket { }
                static final class TicketActions { }
                // Shaped like the vocabulary the generator emits for the guard methods of TicketActions.
                static final class TicketActionsRefs {
                    private TicketActionsRefs() { }
                    static final class HasTitle implements GuardSymbol {
                        private HasTitle() { }
                        public static final GuardName NAME = new GuardName("hasTitle");
                    }
                }
                interface TicketMachines { }
                static final class TicketMachinesRuntime {
                    static Builder builder(TicketActions actions) { return new Builder(); }
                    static final class Builder {
                        Builder observer(MachineObserver observer) { return this; }
                        TicketMachines build() { return new TicketMachines() { }; }
                    }
                }

                // --- "Handle transition outcomes", block 1 (describe)
            """;

    private static final String STUBS = """
                interface StubTickets {
                    Outcome<Ticket, TicketState, TicketTransition> approve(Ticket ticket);
                    <R> CompletableFuture<R> async(java.util.function.Supplier<R> call);
                }
            """;

    private static final String RECOVERY_HEADER = """
            import io.github.graphmaquina.annotation.Timeout;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.FailureKind;
            import io.github.graphmaquina.api.GraphDefinition;
            import io.github.graphmaquina.api.MachineKey;
            import io.github.graphmaquina.api.Outcome;
            import io.github.graphmaquina.api.RejectionReason;
            import io.github.graphmaquina.api.StateMachine;
            import io.github.graphmaquina.api.TransitionContext;
            import io.github.graphmaquina.dsl.StateGraph;
            import io.github.graphmaquina.dsl.TransitionBuilder;
            import io.github.graphmaquina.name.ActionName;
            import io.github.graphmaquina.symbol.ActionSymbol;
            import io.github.graphmaquina.symbol.GuardSymbol;
            import io.github.graphmaquina.symbol.HookSymbol;
            import java.io.IOException;
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;
            import java.net.SocketTimeoutException;
            import java.util.Optional;

            /** Every recovery fragment of docs/actions-and-failures.md, extracted verbatim, compiled against core. */
            public final class GuideRecoveryFragments {
                private GuideRecoveryFragments() { }

                /** Publication entity stand-in. */
                static final class Publication { }
                /** Adapter that returns the action result. */
                interface PublicationAdapter {
                    ActionOutcome publish(Publication publication);
                }
                /** Provider availability failure. */
                static final class ServiceUnavailableException extends RuntimeException {
                    ServiceUnavailableException(String message) { super(message); }
                }
                /** Provider rejection failure. */
                static final class ProviderRejectedException extends RuntimeException {
                    ProviderRejectedException(String message) { super(message); }
                }
                /** Invalid provider response failure. */
                static final class InvalidResponseException extends RuntimeException {
                    InvalidResponseException(String message) { super(message); }
                }
                /** Action symbol names used by the annotation example. */
                static final class PublicationActionsRefs {
                    private PublicationActionsRefs() { }
                    /** Symbol for the publish action. */
                    static final class Publish implements ActionSymbol {
                        private Publish() { }
                    }
                }
                // Shaped like the vocabulary the generator emits for a facade named Publications.
                /** Vocabulary stand-in for the generated publication graph. */
                static final class PublicationsGraph {
                    private PublicationsGraph() { }
                    /** A generated recovery annotation stand-in. */
                    @Target({})
                    @Retention(RetentionPolicy.CLASS)
                    @interface Recovery {
                        Class<? extends FailureKind> kind();
                        PublicationChange transition();
                        Class<? extends Throwable>[] failsOn() default {};
                    }
                    /** A generated transition annotation stand-in. */
                    @Target({ElementType.TYPE, ElementType.METHOD})
                    @Retention(RetentionPolicy.CLASS)
                    @interface Transition {
                        PublicationChange id();
                        PublicationState[] from();
                        PublicationState to();
                        Class<? extends ActionSymbol>[] action() default {};
                        Class<? extends GuardSymbol>[] guards() default {};
                        PublicationChange[] onFailure() default {};
                        Class<? extends Throwable>[] failsOn() default {};
                        Recovery[] recoveries() default {};
                        Timeout[] timeout() default {};
                        Class<? extends HookSymbol>[] afterCommit() default {};
                    }
                }

                // --- "Recover by failure kind and exception type", block 1 (states, identifiers, failure kinds)
            """;

    private static final String COMPOSITION_HEADER = """
            package guide;

            import static guide.GuideCompositionFragments.BookingStatus.BALANCE;
            import static guide.GuideCompositionFragments.BookingStatus.CANCELLED;
            import static guide.GuideCompositionFragments.BookingStatus.CONFIRMED;
            import static guide.GuideCompositionFragments.BookingStatus.DEPOSIT;
            import static guide.GuideCompositionFragments.BookingStatus.REQUESTED;
            import static guide.GuideCompositionFragments.SubscriptionStatus.RENEWAL;

            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphLookup;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.annotation.Timeout;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.GraphDefinition;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.MachineKey;
            import io.github.graphmaquina.api.Machines;
            import io.github.graphmaquina.api.Outcome;
            import io.github.graphmaquina.api.RejectionReason;
            import io.github.graphmaquina.api.TransitionContext;
            import io.github.graphmaquina.dsl.StateGraph;
            import io.github.graphmaquina.runtime.MachineRegistry;
            import io.github.graphmaquina.runtime.StateMachines;
            import io.github.graphmaquina.symbol.ActionSymbol;
            import io.github.graphmaquina.symbol.GuardSymbol;
            import io.github.graphmaquina.symbol.HookSymbol;
            import io.github.graphmaquina.symbol.LookupSymbol;
            import io.github.graphmaquina.symbol.PropertySymbol;
            import java.lang.annotation.ElementType;
            import java.lang.annotation.Repeatable;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;
            import java.time.Duration;
            import java.util.Map;
            import java.util.Optional;
            import java.util.concurrent.CompletionStage;
            import java.util.concurrent.ConcurrentHashMap;

            /** Every composition fragment of docs/composition.md, extracted verbatim, compiled against core. */
            public final class GuideCompositionFragments {
                private GuideCompositionFragments() { }

                /** States of a payment. */
                enum PaymentStatus { AUTHORIZING, CAPTURED, DECLINED, VOIDED }
                /** Identifiers of a payment. */
                enum PaymentTransition { CAPTURE, DECLINE, VOID }
                /** States of a booking. */
                enum BookingStatus { REQUESTED, DEPOSIT, BALANCE, CONFIRMED, CANCELLED }
                /** Identifiers of a booking. */
                enum BookingTransition {
                    BOOK, DEPOSIT_PAID, DEPOSIT_DECLINED, BALANCE_PAID, BALANCE_DECLINED, PAYMENT_VOIDED, NO_ROOM,
                    CANCEL
                }
                /** States of a subscription. */
                enum SubscriptionStatus { ACTIVE, RENEWAL, LAPSED }
                /** Identifiers of a subscription. */
                enum SubscriptionTransition { START_RENEWAL, RENEWED, LAPSE }

                /** Reasons of a payment. */
                enum PaymentRefusal implements RejectionReason {
                    AUTHORIZING("an authorization is captured, declined or voided");
                    private final String text;
                    PaymentRefusal(String text) { this.text = text; }
                    @Override public String text() { return text; }
                }
                /** Reasons of a booking. */
                enum BookingRefusal implements RejectionReason {
                    BOOK_FIRST("a booking is booked first"),
                    DEPOSIT_DECIDES("the deposit payment decides"),
                    BALANCE_DECIDES("the balance payment decides");
                    private final String text;
                    BookingRefusal(String text) { this.text = text; }
                    @Override public String text() { return text; }
                }

                /** Payment identifier stand-in. */
                record PaymentId(String value) { }
                /** Booking identifier stand-in. */
                record BookingId(String value) { }
                /** Payment entity stand-in. */
                static final class Payment {
                    private final PaymentId id;
                    Payment(PaymentId id) { this.id = id; }
                    PaymentId id() { return id; }
                }
                /** Booking entity stand-in, which holds its deposit and its balance. */
                static final class Booking {
                    private final Payment deposit;
                    private final Payment balance;
                    Booking(BookingId id, Payment deposit, Payment balance) {
                        this.deposit = deposit;
                        this.balance = balance;
                    }
                    Optional<Payment> deposit() { return Optional.of(deposit); }
                    Optional<Payment> balance() { return Optional.of(balance); }
                }
                /** Subscription entity stand-in. */
                static final class Subscription { }

                /** Payment facade stand-in. */
                interface Payments extends Machine<Payment, PaymentStatus, PaymentTransition> {
                    Outcome<Payment, PaymentStatus, PaymentTransition> capture(Payment payment);
                }
                /** The port the asynchronous exit asks for a room. */
                interface RoomDesk {
                    CompletionStage<ActionOutcome> holdRoom(
                            TransitionContext<Booking, BookingStatus, BookingTransition> context);
                }

                // Shaped like the vocabulary, symbols and set builder the generator and the processor emit.
                /** Graph vocabulary stand-in of Bookings. */
                static final class BookingsGraph {
                    private BookingsGraph() { }
                    /** A generated definition annotation stand-in. */
                    @Target(ElementType.TYPE)
                    @Retention(RetentionPolicy.CLASS)
                    @interface Definition {
                        BookingStatus initial();
                        BookingStatus[] terminals() default {};
                        BookingStatus[] allowsCycle() default {};
                        Class<? extends PropertySymbol> state();
                        Class<? extends PropertySymbol> id();
                        Class<? extends HookSymbol>[] afterCommit() default {};
                    }
                    /** A generated state policy annotation stand-in. */
                    @Target(ElementType.TYPE)
                    @Retention(RetentionPolicy.CLASS)
                    @Repeatable(StatePolicies.class)
                    @interface StatePolicy {
                        BookingStatus state();
                        BookingRefusal otherwise();
                    }
                    /** Its container. */
                    @Target(ElementType.TYPE)
                    @Retention(RetentionPolicy.CLASS)
                    @interface StatePolicies {
                        StatePolicy[] value();
                    }
                    /** A generated transition annotation stand-in, without recovery rules. */
                    @Target({ElementType.TYPE, ElementType.METHOD})
                    @Retention(RetentionPolicy.CLASS)
                    @Repeatable(Transitions.class)
                    @interface Transition {
                        BookingTransition id();
                        BookingStatus[] from();
                        BookingStatus to();
                        Class<? extends ActionSymbol>[] action() default {};
                        Class<? extends GuardSymbol>[] guards() default {};
                        BookingTransition[] onFailure() default {};
                        Class<? extends Throwable>[] failsOn() default {};
                        Timeout[] timeout() default {};
                        Class<? extends HookSymbol>[] afterCommit() default {};
                    }
                    /** Its container. */
                    @Target({ElementType.TYPE, ElementType.METHOD})
                    @Retention(RetentionPolicy.CLASS)
                    @interface Transitions {
                        Transition[] value();
                    }
                }
                /** Pair vocabulary stand-in of Bookings over Payments. */
                static final class BookingsPayments {
                    private BookingsPayments() { }
                    /** A generated sub-machine annotation stand-in. */
                    @Target(ElementType.TYPE)
                    @Retention(RetentionPolicy.CLASS)
                    @Repeatable(Submachines.class)
                    @interface Submachine {
                        BookingStatus state();
                        Class<? extends PropertySymbol>[] child() default {};
                        Class<? extends PropertySymbol>[] parent() default {};
                        Class<? extends LookupSymbol>[] parentLookup() default {};
                        Exit[] exits();
                    }
                    /** Its container. */
                    @Target(ElementType.TYPE)
                    @Retention(RetentionPolicy.CLASS)
                    @interface Submachines {
                        Submachine[] value();
                    }
                    /** A generated exit annotation stand-in. */
                    @Target({})
                    @Retention(RetentionPolicy.CLASS)
                    @interface Exit {
                        PaymentStatus on();
                        BookingTransition transition();
                    }
                }
                /** Pair vocabulary stand-in of Subscriptions over Payments. */
                static final class SubscriptionsPayments {
                    private SubscriptionsPayments() { }
                    /** A generated sub-machine annotation stand-in. */
                    @Target(ElementType.TYPE)
                    @Retention(RetentionPolicy.CLASS)
                    @Repeatable(Submachines.class)
                    @interface Submachine {
                        SubscriptionStatus state();
                        Class<? extends PropertySymbol>[] child() default {};
                        Class<? extends PropertySymbol>[] parent() default {};
                        Class<? extends LookupSymbol>[] parentLookup() default {};
                        Exit[] exits();
                    }
                    /** Its container. */
                    @Target(ElementType.TYPE)
                    @Retention(RetentionPolicy.CLASS)
                    @interface Submachines {
                        Submachine[] value();
                    }
                    /** A generated exit annotation stand-in. */
                    @Target({})
                    @Retention(RetentionPolicy.CLASS)
                    @interface Exit {
                        PaymentStatus on();
                        SubscriptionTransition transition();
                    }
                }
                /** Property symbols of Booking. */
                static final class BookingRefs {
                    private BookingRefs() { }
                    /** The state property. */
                    static final class Status implements PropertySymbol { private Status() { } }
                    /** The identity property. */
                    static final class Id implements PropertySymbol { private Id() { } }
                    /** The deposit property. */
                    static final class Deposit implements PropertySymbol { private Deposit() { } }
                    /** The balance property. */
                    static final class Balance implements PropertySymbol { private Balance() { } }
                }
                /** Property symbols of Subscription. */
                static final class SubscriptionRefs {
                    private SubscriptionRefs() { }
                    /** The renewal property. */
                    static final class Renewal implements PropertySymbol { private Renewal() { } }
                }
                /** Lookup symbols of BillingLookups. */
                static final class BillingLookupsRefs {
                    private BillingLookupsRefs() { }
                    /** The booking lookup. */
                    static final class BookingOf implements LookupSymbol { private BookingOf() { } }
                    /** The subscription lookup. */
                    static final class SubscriptionOf implements LookupSymbol { private SubscriptionOf() { } }
                }
                /** Action symbols of BookingActions. */
                static final class BookingActionsRefs {
                    private BookingActionsRefs() { }
                    /** The room action. */
                    static final class HoldRoom implements ActionSymbol { private HoldRoom() { } }
                    /** The cancel action. */
                    static final class Cancel implements ActionSymbol { private Cancel() { } }
                }
                /** Set stand-in. */
                interface BillingMachines extends Machines {
                    Bookings bookings();
                    Subscriptions subscriptions();
                    Payments payments();
                }
                /** Generated set builder stand-in. */
                static final class BillingMachinesRuntime {
                    private BillingMachinesRuntime() { }
                    static Builder builder(Duration asyncTimeout, BookingActions bookingActions,
                            BillingLookups billingLookups) {
                        return new Builder();
                    }
                    /** The builder. */
                    static final class Builder {
                        Builder asyncTimeout(Class<? extends Machine<?, ?, ?>> machine, Duration timeout) {
                            return this;
                        }
                        BillingMachines build() {
                            throw new UnsupportedOperationException("compiled, never run");
                        }
                    }
                }

                /** States of a stay. */
                enum StayStatus { REQUESTED, PAYING, CONFIRMED, CANCELLED }
                /** Identifiers of a stay. */
                enum StayTransition { BOOK, CONFIRM, CANCEL }
                /** Reasons of a stay. */
                enum StayRefusal implements RejectionReason {
                    BOOK_FIRST("a stay is booked first"),
                    PAYMENT_DECIDES("the payment decides");
                    private final String text;
                    StayRefusal(String text) { this.text = text; }
                    @Override public String text() { return text; }
                }
                /** A stay, which is its own payment. */
                static final class Stay {
                    final String id;
                    StayStatus status = StayStatus.REQUESTED;
                    PaymentStatus paymentStatus = PaymentStatus.AUTHORIZING;
                    Stay(String id) { this.id = id; }
                }
                static final MachineKey<Stay, StayStatus, StayTransition> STAYS =
                        MachineKey.of(Stay.class, StayStatus.class, StayTransition.class);
                static final MachineKey<Stay, PaymentStatus, PaymentTransition> STAY_PAYMENTS =
                        MachineKey.of(Stay.class, PaymentStatus.class, PaymentTransition.class);

                // --- "Compose machines", block 1 (the Bookings interface)
            """;

    private static final String FLOW_HEADER = """
            package guide;

            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphHook;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.CascadePolicy;
            import io.github.graphmaquina.api.CommitContext;
            import io.github.graphmaquina.api.FlowEntry;
            import io.github.graphmaquina.api.FlowKey;
            import io.github.graphmaquina.api.FlowView;
            import io.github.graphmaquina.api.GraphDefinition;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            import io.github.graphmaquina.api.TransitionContext;
            import io.github.graphmaquina.error.CallFailedException;
            import io.github.graphmaquina.runtime.MachineRegistry;
            import io.github.graphmaquina.runtime.StateMachines;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.Optional;

            /** Every flow fragment of docs/call-flow.md, extracted verbatim, compiled against core. */
            public final class GuideFlowFragments {
                private GuideFlowFragments() { }

                /** States of an order. */
                enum OrderStatus { NEW, CANCELLED }
                /** Identifiers of an order. */
                enum OrderTransition { CANCEL }
                /** States of an item. */
                enum ItemStatus { PENDING, CANCELLED }
                /** Identifiers of an item. */
                enum ItemTransition { CANCEL }

                /** Order entity stand-in, which holds its id, its status, its items and the items it restocked. */
                static final class Order {
                    private final List<Item> items = new ArrayList<>();
                    private final List<Item> restocked = new ArrayList<>();
                    private OrderStatus status = OrderStatus.NEW;
                    OrderId id() { return new OrderId("o-1"); }
                    OrderStatus status() { return status; }
                    void setStatus(OrderStatus next) { status = next; }
                    List<Item> items() { return items; }
                    void restocked(Item item) { restocked.add(item); }
                }
                /** Item entity stand-in: its id, its status, and the batch it went back to stock in. */
                static final class Item {
                    private Optional<BatchId> restockedIn = Optional.empty();
                    private ItemStatus status = ItemStatus.PENDING;
                    ItemId id() { return new ItemId("i-1"); }
                    ItemStatus status() { return status; }
                    void setStatus(ItemStatus next) { status = next; }
                    void restockedIn(BatchId batch) { restockedIn = Optional.of(batch); }
                }
                /** Order identifier stand-in. */
                record OrderId(String value) { }
                /** Item identifier stand-in. */
                record ItemId(String value) { }
                /** Batch identifier stand-in. */
                record BatchId(String value) { }
                /** Restock stand-in: the batch an item goes back to stock in and the order it leaves. */
                record Restock(BatchId batch, Order order) { }
                /** Item facade stand-in. */
                interface Items extends Machine<Item, ItemStatus, ItemTransition> { }
                /** Order facade stand-in, whose cancel takes the cancellation identifier as its input. */
                interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                    Outcome<Order, OrderStatus, OrderTransition> cancel(Order order, BatchId cancellationId);
                }

                // --- "The call's flow", block 1 (the keys)
            """;

    private static final String ELIGIBILITY_HEADER = """
            import io.github.graphmaquina.annotation.GraphGuard;
            import io.github.graphmaquina.api.Eligibility;
            import io.github.graphmaquina.api.GuardContext;
            import io.github.graphmaquina.api.GuardResult;
            import io.github.graphmaquina.api.RejectionReason;
            import io.github.graphmaquina.api.StateMachine;
            import io.github.graphmaquina.error.EligibilityCheckException;
            import java.util.concurrent.CompletableFuture;

            /** Every fragment of docs/eligibility.md that GuideCopiesTest does not read, compiled against core. */
            public final class GuideEligibilityFragments {
                private GuideEligibilityFragments() { }

                /** States of an order. */
                enum OrderStatus { NEW, PAID, PAYMENT_DECLINED, SHIPPED, CANCELLED }
                /** Identifiers of an order. */
                enum OrderTransition { PAY, PAYMENT_DECLINED, RETRY, SHIP, CANCEL }
                /** Order entity stand-in. */
                static final class Order { }
                /** Batch identifier stand-in, the input of a cancellation. */
                record BatchId(String value) { }
                /** States of a payout. */
                enum PayoutStatus { READY, PAID }
                /** Identifiers of a payout. */
                enum PayoutTransition { PAY }
                /** The constant of the payout's own that its guard gives. */
                enum PayoutRefusal implements RejectionReason { PAYEE_NOT_READY }
                /** States of an account. */
                enum AccountStatus { NEW, ACTIVE }
                /** Identifiers of an account. */
                enum AccountTransition { ACTIVATE }
                /** The account's reasons. */
                enum AccountRefusal implements RejectionReason { NEW }
                /** Account entity stand-in. */
                static final class Account { }
                /** Payout entity stand-in. */
                record Payout(Account payee) { }
                /** The payout's port to the check of the account machine. */
                interface PayeeAccounts {
                    Eligibility<Account, AccountStatus, AccountTransition> canActivate(Account account);
                }

                // --- "Check through the DSL", block 1 (both checks), wrapped in a method
                static void ask(StateMachine<Order, OrderStatus, OrderTransition> machine, Order order) {
            """;

    @Test
    void everyOutcomeFragmentOfTheGuideCompilesAgainstThePublishedCore(@TempDir Path workDir) throws IOException {
        List<String> guide = Fragments.OUTCOME.page.lines();

        assertJavaBlockCount(guide, SECTION_HEADING, 5);

        StringBuilder source = new StringBuilder(HEADER);
        source.append(blockAfter(guide, SECTION_HEADING, 1)).append('\n');
        source.append("    // --- block 2 (TransitionResponse and httpStatus)\n");
        source.append(blockAfter(guide, SECTION_HEADING, 2)).append('\n');
        source.append("    // --- block 3 (asX), wrapped in a method\n");
        source.append("    static void narrow(Outcome<Ticket, TicketState, TicketTransition> outcome) {\n");
        source.append(blockAfter(guide, SECTION_HEADING, 3)).append("    }\n\n");
        source.append("    // --- block 4 (detail switch)\n");
        source.append(blockAfter(guide, SECTION_HEADING, 4)).append('\n');
        source.append("    // --- block 5 (handle a failed call)\n");
        source.append(blockAfter(guide, SECTION_HEADING, 5)).append('\n');
        source.append("    // --- the async completion callback block, wrapped in a method\n").append(STUBS);
        source.append("    static void handle(StubTickets tickets, Ticket ticket) {\n");
        source.append(blockStarting(GuidePage.ASYNC.lines(), FUTURE_PREFIX)).append("    }\n\n");
        source.append("    // --- the observer example, wrapped in a method\n");
        source.append("    static void observeTheSet() {\n");
        source.append(blockStarting(GuidePage.COMMIT_AND_PERSISTENCE.lines(), OBSERVER_PREFIX))
                .append("    }\n}\n");

        assertCompile(workDir, Fragments.OUTCOME, source);
    }

    /** Compiles the recovery section's five Java blocks against the staged core jar. */
    @Test
    void everyRecoveryFragmentOfTheGuideCompilesAgainstThePublishedCore(@TempDir Path workDir) throws IOException {
        List<String> guide = Fragments.RECOVERY.page.lines();

        assertJavaBlockCount(guide, RECOVERY_HEADING, 5);

        StringBuilder source = new StringBuilder(RECOVERY_HEADER);
        source.append(blockAfter(guide, RECOVERY_HEADING, 1)).append('\n');
        source.append("    // --- block 2 (the DSL declaration), wrapped in a method\n");
        source.append("    static void declare(MachineKey<Publication, PublicationState, PublicationChange> key,\n");
        source.append("            PublicationAdapter adapter) {\n");
        source.append(blockAfter(guide, RECOVERY_HEADING, 2)).append("    }\n\n");
        source.append("    // --- block 3 (the annotated operation), on a facade\n");
        source.append("    /** Publication facade stand-in for the annotation sample. */\n");
        source.append("    interface Publications {\n");
        source.append(blockAfter(guide, RECOVERY_HEADING, 3)).append("    }\n\n");
        source.append("    // --- block 4 (the most specific type), applied to an edge\n");
        source.append("    static void mostSpecific(\n");
        source.append("            TransitionBuilder<Publication, PublicationState, PublicationChange> edge) {\n");
        source.append("        edge\n").append(blockAfter(guide, RECOVERY_HEADING, 4)).append("        ;\n    }\n\n");
        source.append("    // --- block 5 (reading the kind), wrapped in a method\n");
        source.append("    static void read(StateMachine<Publication, PublicationState, PublicationChange> machine,\n");
        source.append("            Publication publication) {\n");
        source.append(blockAfter(guide, RECOVERY_HEADING, 5)).append("    }\n}\n");

        assertCompile(workDir, Fragments.RECOVERY, source);
    }

    /** Compiles the composition section's eight Java blocks against the staged core jar. */
    @Test
    void everyCompositionFragmentOfTheGuideCompilesAgainstThePublishedCore(@TempDir Path workDir) throws IOException {
        List<String> guide = Fragments.COMPOSITION.page.lines();

        assertJavaBlockCount(guide, COMPOSITION_HEADING, 8);

        StringBuilder source = new StringBuilder(COMPOSITION_HEADER);
        source.append(blockAfter(guide, COMPOSITION_HEADING, 1)).append('\n');
        source.append("    // --- block 2 (the lookups), on their host\n");
        source.append("    /** Lookup host stand-in. */\n");
        source.append("    static final class BillingLookups {\n");
        source.append("        private final Map<PaymentId, Booking> bookings = new ConcurrentHashMap<>();\n");
        source.append("        private final Map<PaymentId, Subscription> subscriptions =\n");
        source.append("                new ConcurrentHashMap<>();\n");
        source.append("        void register(Booking booking) { }\n");
        source.append(blockAfter(guide, COMPOSITION_HEADING, 2)).append("    }\n\n");
        source.append("    // --- blocks 3 and 4 (the set, then a booking and its deposit), wrapped in a method\n");
        source.append("    static void book(RoomDesk desk) {\n");
        source.append(blockAfter(guide, COMPOSITION_HEADING, 3));
        source.append(blockAfter(guide, COMPOSITION_HEADING, 4)).append("    }\n\n");
        source.append("    // --- block 5 (the interrupting action), on its host\n");
        source.append("    /** Action host stand-in. */\n");
        source.append("    static final class BookingActions {\n");
        source.append("        BookingActions(RoomDesk desk) { }\n");
        source.append(blockAfter(guide, COMPOSITION_HEADING, 5)).append("    }\n\n");
        appendSecondParentAndSameEntityBlocks(source, guide);

        assertCompile(workDir, Fragments.COMPOSITION, source);
    }

    /** Appends the composition section's blocks 6 to 8 and closes the generated class. */
    private static void appendSecondParentAndSameEntityBlocks(StringBuilder source, List<String> guide) {
        source.append("    // --- block 6 (the second parent's binding), on its facade\n");
        source.append("    /** Subscription facade stand-in, which binds the reusable payment machine. */\n");
        source.append(blockAfter(guide, COMPOSITION_HEADING, 6));
        source.append("    interface Subscriptions\n");
        source.append("            extends Machine<Subscription, SubscriptionStatus, SubscriptionTransition> { }\n\n");
        source.append("    // --- block 7 (a child over the parent's own entity)\n");
        source.append(blockAfter(guide, COMPOSITION_HEADING, 7)).append('\n');
        source.append("    // --- block 8 (both machines over one entity)\n");
        source.append(blockAfter(guide, COMPOSITION_HEADING, 8)).append("}\n");
    }

    /** Compiles the flow section's seven Java blocks against the staged core jar. */
    @Test
    void everyFlowFragmentOfTheGuideCompilesAgainstThePublishedCore(@TempDir Path workDir) throws IOException {
        List<String> guide = Fragments.FLOW.page.lines();

        assertJavaBlockCount(guide, FLOW_HEADING, 7);

        StringBuilder source = new StringBuilder(FLOW_HEADER);
        source.append(blockAfter(guide, FLOW_HEADING, 1)).append('\n');
        source.append("    // --- block 2 (the order's action), on its host\n");
        source.append("    /** Order action host stand-in. */\n");
        source.append("    static final class OrderActions {\n");
        source.append(blockAfter(guide, FLOW_HEADING, 2)).append("    }\n\n");
        source.append("    // --- blocks 3 and 4 (the item's action and its hook), on their host\n");
        source.append("    /** Item action host stand-in. */\n");
        source.append("    static final class ItemActions {\n");
        source.append(blockAfter(guide, FLOW_HEADING, 3)).append('\n');
        source.append(blockAfter(guide, FLOW_HEADING, 4)).append("    }\n\n");
        source.append("    // --- block 5 (reading the flow after the call), on its host\n");
        source.append("    /** Cancellation handler stand-in. */\n");
        source.append("    static final class CancellationHandler {\n");
        source.append(blockAfter(guide, FLOW_HEADING, 5)).append("    }\n\n");
        source.append("    // --- block 6 (a registry whose order machine records its trail), on its host\n");
        source.append("    /** Registry factory stand-in. */\n");
        source.append("    static final class Shop {\n");
        source.append(blockAfter(guide, FLOW_HEADING, 6)).append("    }\n\n");
        source.append("    // --- block 7 (the trail as lines), on its host\n");
        source.append("    /** Trail printer stand-in. */\n");
        source.append("    static final class Timeline {\n");
        source.append(blockAfter(guide, FLOW_HEADING, 7)).append("    }\n}\n");

        assertCompile(workDir, Fragments.FLOW, source);
    }

    /**
     * Compiles the five Java blocks of the eligibility page that quote no file of the example, one in each of the
     * sections on the DSL, on reading the answer, on a check that cannot answer, on asynchronous guards and on a guard
     * that checks another machine, against the staged core jar. The page's other blocks quote the example, as
     * GuideCopiesTest checks, so the page holds no Java block that neither test reads.
     */
    @Test
    void everyEligibilityFragmentOfTheGuideCompilesAgainstThePublishedCore(@TempDir Path workDir)
            throws IOException {
        List<String> guide = Fragments.ELIGIBILITY.page.lines();

        assertEquals(ELIGIBILITY_BLOCKS, MarkdownPage.allBlocks(guide, Language.JAVA).size(), "the eligibility page's"
                + " Java blocks are the ones this test and GuideCopiesTest read: update both to match the page");
        assertJavaBlockCount(guide, ELIGIBILITY_DSL_HEADING, 1);
        assertJavaBlockCount(guide, ELIGIBILITY_ANSWER_HEADING, 1);
        assertJavaBlockCount(guide, ELIGIBILITY_FAILURE_HEADING, 1);
        assertJavaBlockCount(guide, ELIGIBILITY_ASYNC_HEADING, 1);
        assertJavaBlockCount(guide, ELIGIBILITY_GUARD_HEADING, 1);

        StringBuilder source = new StringBuilder(ELIGIBILITY_HEADER);
        source.append(blockAfter(guide, ELIGIBILITY_DSL_HEADING, 1)).append("    }\n\n");
        source.append("    // --- \"Read the answer\", block 1 (the button)\n");
        source.append(blockAfter(guide, ELIGIBILITY_ANSWER_HEADING, 1)).append('\n');
        source.append("    // --- \"When a check cannot answer\", block 1 (a check that fails)\n");
        source.append(blockAfter(guide, ELIGIBILITY_FAILURE_HEADING, 1)).append('\n');
        source.append("    // --- \"Asynchronous guards and the deadline\", block 1, wrapped in a method\n");
        source.append("    static void later(StateMachine<Order, OrderStatus, OrderTransition> machine,\n");
        source.append("            Order order) {\n");
        source.append(blockAfter(guide, ELIGIBILITY_ASYNC_HEADING, 1)).append("    }\n\n");
        source.append("    // --- \"Check another machine from a guard\", block 1, a guard on a host with its port\n");
        source.append("    record PayoutGuards(PayeeAccounts accounts) {\n");
        source.append(blockAfter(guide, ELIGIBILITY_GUARD_HEADING, 1)).append("    }\n}\n");

        assertCompile(workDir, Fragments.ELIGIBILITY, source);
    }

    /**
     * Fails unless {@code heading} has {@code expected} java blocks after it and before the next heading of its
     * level or higher. Headings are matched outside code fences only.
     */
    private static void assertJavaBlockCount(List<String> guide, String heading, int expected) {
        MarkdownPage.assertJavaBlocks(guide, heading, expected, MarkdownPage.Title.GUIDE);
    }

    /**
     * Returns the {@code n}th java block after {@code heading} and before the next heading of its level or higher.
     * Headings are matched outside code fences only. Fails when the block is missing or blank.
     */
    private static String blockAfter(List<String> guide, String heading, int n) {
        return MarkdownPage.javaBlock(guide, heading, n, MarkdownPage.Title.GUIDE);
    }

    /** Returns the first java block whose first line starts with the prefix. Fails when there is none. */
    private static String blockStarting(List<String> guide, String prefix) {
        String block = MarkdownPage.allBlocks(guide, Language.JAVA).stream()
                .map(MarkdownPage.Block::content)
                .filter((String content) -> content.startsWith(prefix))
                .findFirst().orElse("");
        assertFalse(block.isEmpty(), "no non-empty java block starting with '" + prefix + "' in the guide");
        return block;
    }

    /** Fails unless {@code source}, which holds {@code fragments}, compiles against the published core alone. */
    private static void assertCompile(Path workDir, Fragments fragments, StringBuilder source) throws IOException {
        List<String> diagnostics = Javac.compile(fragments.mainClass.write(workDir, source), publishedCore()).report();
        assertTrue(diagnostics.isEmpty(), "the guide's " + fragments.name().toLowerCase(Locale.ROOT)
                + " fragments must compile against the published core:\n" + String.join("\n", diagnostics)
                + "\n--- generated " + fragments.mainClass.sourceFile() + " ---\n" + source);
    }

    /** Resolves the staged core jar shared by every fragment compilation. */
    private static ClassPath publishedCore() {
        Path coreJar = PublishedModule.CORE.file(Artifact.JAR);
        assertTrue(Files.isRegularFile(coreJar), "the published core jar is missing: " + coreJar);
        return ClassPath.of(coreJar);
    }
}
