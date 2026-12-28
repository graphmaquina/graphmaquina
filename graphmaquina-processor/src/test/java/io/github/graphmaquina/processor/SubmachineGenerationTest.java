package io.github.graphmaquina.processor;

import static io.github.graphmaquina.processor.SmallMachine.BOUND;
import static io.github.graphmaquina.processor.SmallMachine.DONE;
import static io.github.graphmaquina.processor.SmallMachine.FINISH;
import static io.github.graphmaquina.processor.SmallMachine.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * The companions and the set generated for annotated sub-machines, compiled and run. {@code Bookings} binds
 * {@code Payments} in two states, finding the parent through a static lookup in one and an instance lookup in the
 * other; {@code Orders} binds the same {@code Payments} through a property of each entity, and {@code Reviews}, a
 * machine over the orders themselves. The set builds the definition of each child once and hands it to every parent,
 * it treats as asynchronous exactly the machines the registry requires a timeout of, and, built with
 * {@code recordTrail}, it lists the exits and the starts a call runs in that call's trail.
 */
class SubmachineGenerationTest {

    /** What a call answers when a descendant it starts takes longer than the timeout it was given. */
    private static final String LATE_DESCENDANT =
            "ACTION NONE TimeoutException OPEN WAIT DONE OPEN 0 false false 1";

    private static final TypeName BILLING_RUNTIME = new TypeName("fx.BillingRuntime");
    private static final TypeName BOOKING_LOOKUPS_NAME = new TypeName("fx.BookingLookups");
    private static final TypeName ORDERS_NAME = new TypeName("fx.Orders");
    private static final TypeName BILLING_NAME = new TypeName("fx.Billing");
    private static final TypeName LEAF_FACADE = new TypeName("fx.Leaf");

    /** The names of the two enums of a machine, alone in its package or after the name of its facade. */
    private static final SimpleName STATE_ENUM = new SimpleName("State");
    private static final SimpleName ID_ENUM = new SimpleName("Id");

    /** The line of the deposit lookup that finds the booking of a payment. */
    private static final String DEPOSIT_FOUND = "        return Optional.ofNullable(DEPOSITS.get(payment.id()));";

    /** The calls on {@code BillingRuntime} that give a scenario its set, which may read its {@code ledger}. */
    @RequiredArgsConstructor
    private enum BuilderCall {
        LEDGER_ALONE("builder(ledger)"),
        FIXED_CLOCK_AND_TRAIL("builder(ledger).clock(java.time.InstantSource.fixed(java.time.Instant.parse(\""
                + Fixtures.NOON + "\"))).recordTrail()"),
        ASYNC_TIMEOUT("builder(Duration.ofSeconds(5), new BookingActions(), ledger)"
                + ".asyncTimeout(Payments.class, Duration.ofSeconds(2))");

        private final String source;
    }

    /** The machines of {@link #initialDescendants}, each with its states and its identifiers. */
    @RequiredArgsConstructor
    private enum Descendant {
        ROOT(new SimpleName("Root"), List.of(OPEN, BOUND, DONE),
                List.of(new TransitionName("ENTER"), new TransitionName("ACCEPT"), FINISH)),
        MID(new SimpleName("Mid"), List.of(new StateName("WAIT"), DONE), List.of(FINISH)),
        LEAF(new SimpleName("Leaf"), List.of(OPEN, DONE), List.of(FINISH)),
        STARTER(new SimpleName("Starter"), List.of(OPEN, DONE), List.of(FINISH));

        private final SimpleName facade;
        private final List<StateName> states;
        private final List<TransitionName> ids;
    }

    /** The calls that start the descendants of {@link #initialDescendants}, each through the machine that has it. */
    @RequiredArgsConstructor
    private enum Entry {
        OWN(Descendant.ROOT, new MemberName("root"), new MemberName("enter")),
        IMPLICIT(Descendant.STARTER, new MemberName("starter"), new MemberName("finish"));

        private final Descendant caller;
        private final MemberName accessor;
        private final MemberName operation;
    }

    /** The parents of {@link #qualifiedParents}, each with the field of the child that names it. */
    @RequiredArgsConstructor
    private enum QualifiedParent {
        FIRST(new PackageName("fx.a"), new MemberName("first"), ""),
        SECOND(new PackageName("fx.b"), new MemberName("second"), ", action = fx.ActionsRefs.Finish.class");

        private final PackageName home;
        private final MemberName field;

        /** What the edge of the parent's exit declares besides its ends: nothing, or its asynchronous action. */
        private final String exitAction;
    }

    /** The entity {@code Payment} of the billing fixture. */
    private static final String PAYMENT = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.Optional;
            /** Payment of the billing fixture. */
            public final class Payment {
                private final String id;
                @GraphProperty private PaymentStatus status = PaymentStatus.PENDING;
                private Optional<Order> order = Optional.empty();
                public Payment(String id) { this.id = id; }
                @GraphProperty public String id() { return id; }
                public PaymentStatus status() { return status; }
                public void status(PaymentStatus value) { status = value; }
                @GraphProperty public Optional<Order> order() { return order; }
                void attach(Order value) { order = Optional.of(value); }
            }
            """;

    /** The entity {@code Booking}, whose payments are its deposit and its balance. */
    private static final String BOOKING = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.Optional;
            /** Booking of the billing fixture. */
            public final class Booking {
                private final String id;
                @GraphProperty private BookingStatus status = BookingStatus.REQUESTED;
                private final Payment deposit;
                private final Payment balance;
                public Booking(String id, Payment deposit, Payment balance) {
                    this.id = id;
                    this.deposit = deposit;
                    this.balance = balance;
                }
                @GraphProperty public String id() { return id; }
                public BookingStatus status() { return status; }
                public void status(BookingStatus value) { status = value; }
                @GraphProperty public Optional<Payment> deposit() { return Optional.of(deposit); }
                @GraphProperty public Optional<Payment> balance() { return Optional.of(balance); }
            }
            """;

    /** The entity {@code Order}, which owns a payment and a review. */
    private static final String ORDER = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.Optional;
            /** Order of the billing fixture. */
            public final class Order {
                private final String id;
                @GraphProperty private OrderStatus status = OrderStatus.NEW;
                @GraphProperty private ReviewStatus review = ReviewStatus.PENDING;
                private final Payment payment;
                public Order(String id, Payment payment) {
                    this.id = id;
                    this.payment = payment;
                    payment.attach(this);
                }
                @GraphProperty public String id() { return id; }
                public OrderStatus status() { return status; }
                public void status(OrderStatus value) { status = value; }
                public ReviewStatus review() { return review; }
                public void review(ReviewStatus value) { review = value; }
                @GraphProperty public Optional<Payment> payment() { return Optional.of(payment); }
            }
            """;

    /** The static lookup of the booking of a deposit. */
    private static final String BOOKING_LOOKUPS = """
            package fx;
            import io.github.graphmaquina.annotation.GraphLookup;
            import java.util.HashMap;
            import java.util.Map;
            import java.util.Optional;
            /** BookingLookups of the billing fixture. */
            public final class BookingLookups {
                private static final Map<String, Booking> DEPOSITS = new HashMap<>();
                public static void register(Booking booking) {
                    DEPOSITS.put(booking.deposit().orElseThrow().id(), booking);
                }
                @GraphLookup public static Optional<Booking> depositOf(Payment payment) {
                    return Optional.ofNullable(DEPOSITS.get(payment.id()));
                }
            }
            """;

    /** The instance lookup of the booking of a balance. */
    private static final String LEDGER = """
            package fx;
            import io.github.graphmaquina.annotation.GraphLookup;
            import java.util.HashMap;
            import java.util.Map;
            import java.util.Optional;
            /** Ledger of the billing fixture. */
            public final class Ledger {
                private final Map<String, Booking> balances = new HashMap<>();
                public void register(Booking booking) {
                    balances.put(booking.balance().orElseThrow().id(), booking);
                }
                @GraphLookup public Optional<Booking> balanceOf(Payment payment) {
                    return Optional.ofNullable(balances.get(payment.id()));
                }
            }
            """;

    /** The machine of the payments, the child of two parents. */
    private static final String PAYMENTS = """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            import static fx.PaymentStatus.*;
            import static fx.PaymentTransition.*;
            /** Machine of the billing fixture. */
            @GenerateGraphApi(reasons = Refusal.class)
            @PaymentsGraph.Definition(initial = PENDING, terminals = {CAPTURED, DECLINED},
                state = PaymentRefs.Status.class, id = PaymentRefs.Id.class)
            @PaymentsGraph.StatePolicy(state = PENDING, otherwise = Refusal.PAYMENT_CAPTURED_OR_DECLINED)
            public interface Payments extends Machine<Payment, PaymentStatus, PaymentTransition> {
                @PaymentsGraph.Transition(id = CAPTURE, from = PENDING, to = CAPTURED)
                Outcome<Payment, PaymentStatus, PaymentTransition> capture(Payment payment);
                @PaymentsGraph.Transition(id = DECLINE, from = PENDING, to = DECLINED)
                Outcome<Payment, PaymentStatus, PaymentTransition> decline(Payment payment);
            }
            """;

    /** The machine of the bookings: two states bind the payments. */
    private static final String BOOKINGS = """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            import static fx.BookingStatus.*;
            import static fx.BookingTransition.*;
            /** Machine of the billing fixture. */
            @GenerateGraphApi(reasons = Refusal.class)
            @GraphPeers(Payments.class)
            @BookingsGraph.Definition(initial = REQUESTED, terminals = {CONFIRMED, CANCELLED},
                state = BookingRefs.Status.class, id = BookingRefs.Id.class)
            @BookingsGraph.StatePolicy(state = REQUESTED, otherwise = Refusal.BOOKING_REQUESTED_FIRST)
            @BookingsGraph.StatePolicy(state = DEPOSIT, otherwise = Refusal.DEPOSIT_DECIDES)
            @BookingsGraph.StatePolicy(state = BALANCE, otherwise = Refusal.BALANCE_DECIDES)
            @BookingsGraph.Transition(id = DEPOSIT_PAID, from = DEPOSIT, to = BALANCE)
            @BookingsGraph.Transition(id = BALANCE_PAID, from = BALANCE, to = CONFIRMED)
            @BookingsGraph.Transition(id = DECLINE, from = {DEPOSIT, BALANCE}, to = CANCELLED)
            @BookingsPayments.Submachine(state = DEPOSIT, child = BookingRefs.Deposit.class,
                parentLookup = BookingLookupsRefs.DepositOf.class,
                exits = {@BookingsPayments.Exit(on = PaymentStatus.CAPTURED, transition = DEPOSIT_PAID),
                         @BookingsPayments.Exit(on = PaymentStatus.DECLINED, transition = DECLINE)})
            @BookingsPayments.Submachine(state = BALANCE, child = BookingRefs.Balance.class,
                parentLookup = LedgerRefs.BalanceOf.class,
                exits = {@BookingsPayments.Exit(on = PaymentStatus.CAPTURED, transition = BALANCE_PAID),
                         @BookingsPayments.Exit(on = PaymentStatus.DECLINED, transition = DECLINE)})
            public interface Bookings extends Machine<Booking, BookingStatus, BookingTransition> {
                @BookingsGraph.Transition(id = BOOK, from = REQUESTED, to = DEPOSIT)
                Outcome<Booking, BookingStatus, BookingTransition> book(Booking booking);
                @BookingsGraph.Transition(id = CANCEL, from = {DEPOSIT, BALANCE}, to = CANCELLED)
                Outcome<Booking, BookingStatus, BookingTransition> cancel(Booking booking);
            }
            """;

    /** The machine of the reviews, a child of the orders. */
    private static final String REVIEWS = """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            import static fx.ReviewStatus.*;
            import static fx.ReviewTransition.*;
            /** Machine of the billing fixture. */
            @GenerateGraphApi(reasons = Refusal.class)
            @ReviewsGraph.Definition(initial = PENDING, terminals = APPROVED,
                state = OrderRefs.Review.class, id = OrderRefs.Id.class)
            @ReviewsGraph.StatePolicy(state = PENDING, otherwise = Refusal.ORDER_APPROVED)
            public interface Reviews extends Machine<Order, ReviewStatus, ReviewTransition> {
                @ReviewsGraph.Transition(id = APPROVE, from = PENDING, to = APPROVED)
                Outcome<Order, ReviewStatus, ReviewTransition> approve(Order order);
            }
            """;

    /** The machine of the orders: a review, then a payment. */
    private static final String ORDERS = """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            import static fx.OrderStatus.*;
            import static fx.OrderTransition.*;
            /** Machine of the billing fixture. */
            @GenerateGraphApi(reasons = Refusal.class)
            @GraphPeers({Reviews.class, Payments.class})
            @OrdersGraph.Definition(initial = NEW, terminals = {SETTLED, UNPAID},
                state = OrderRefs.Status.class, id = OrderRefs.Id.class)
            @OrdersGraph.StatePolicy(state = NEW, otherwise = Refusal.ORDER_SUBMITTED_FIRST)
            @OrdersGraph.StatePolicy(state = REVIEW, otherwise = Refusal.THE_REVIEW_DECIDES)
            @OrdersGraph.StatePolicy(state = PAYING, otherwise = Refusal.PAYMENT_DECIDES)
            @OrdersGraph.Transition(id = ACCEPT, from = REVIEW, to = PAYING)
            @OrdersGraph.Transition(id = SETTLE, from = PAYING, to = SETTLED)
            @OrdersGraph.Transition(id = FAIL, from = PAYING, to = UNPAID)
            @OrdersReviews.Submachine(state = REVIEW,
                exits = @OrdersReviews.Exit(on = ReviewStatus.APPROVED, transition = ACCEPT))
            @OrdersPayments.Submachine(state = PAYING, child = OrderRefs.Payment.class,
                parent = PaymentRefs.Order.class,
                exits = {@OrdersPayments.Exit(on = PaymentStatus.CAPTURED, transition = SETTLE),
                         @OrdersPayments.Exit(on = PaymentStatus.DECLINED, transition = FAIL)})
            public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                @OrdersGraph.Transition(id = SUBMIT, from = NEW, to = REVIEW)
                Outcome<Order, OrderStatus, OrderTransition> submit(Order order);
            }
            """;

    /** The set that holds the four machines, the children after their parents. */
    private static final String BILLING = """
            package fx;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            /** Generated set of the billing fixture. */
            @StateGraphs
            public interface Billing extends Machines {
                Bookings bookings();
                Orders orders();
                Payments payments();
                Reviews reviews();
            }
            """;

    @Test
    void theParentsCompanionTakesEachChildsDefinitionAndBindsIt() {
        Compilation.Result result = Compilation.compileTyped(billing());

        assertTrue(result.success(), result.describe());
        String bookings = result.generated(FxTypes.BOOKINGS_RUNTIME);
        String comment = GeneratedLayout.commentLine(5);
        assertTrue(bookings.contains("/**" + comment + "The definition, built from the annotations of {@link Bookings}."
                + " One parameter per machine it binds" + comment + "as a sub-machine, which takes its definition, then"
                + " one per class with instance members.\n" + " ".repeat(5) + "*" + comment + "@param paymentsGraph the"
                + " definition of {@code fx.Payments}, which the graph binds as a sub-machine" + comment
                + "@param ledger the {@code fx.Ledger} whose instance members the graph calls" + comment
                + "@return the definition\n"
                + " ".repeat(5) + "*/\n"), bookings);
        assertTrue(bookings.contains("public static GraphDefinition<Booking, BookingStatus, BookingTransition> graph("
                + "GraphDefinition<Payment, PaymentStatus, PaymentTransition> paymentsGraph, Ledger ledger)"),
                bookings);
        String chain = " ".repeat(16);
        assertTrue(bookings.contains(" ".repeat(8) + "graph = graph.submachine(BookingStatus.DEPOSIT, paymentsGraph,"
                + " (Booking booking) -> booking.deposit(), (Payment payment) -> BookingLookups.depositOf(payment))\n"
                + chain + ".exit(PaymentStatus.CAPTURED, BookingTransition.DEPOSIT_PAID)\n"
                + chain + ".exit(PaymentStatus.DECLINED, BookingTransition.DECLINE)\n"
                + chain + ".endSubmachine();\n"), bookings);
        assertTrue(bookings.contains(".submachine(BookingStatus.BALANCE, paymentsGraph, (Booking booking) ->"
                + " booking.balance(), (Payment payment) -> ledger.balanceOf(payment))"), bookings);
        String orders = result.generated(new TypeName("fx.OrdersRuntime"));
        assertTrue(orders.contains("graph(GraphDefinition<Order, ReviewStatus, ReviewTransition> reviewsGraph,"
                + " GraphDefinition<Payment, PaymentStatus, PaymentTransition> paymentsGraph)"), orders);
        assertTrue(orders.contains(".submachine(OrderStatus.REVIEW, reviewsGraph)\n"), orders);
        assertTrue(orders.contains(".submachine(OrderStatus.PAYING, paymentsGraph, (Order order) -> order.payment(),"
                + " (Payment payment) -> payment.order())"), orders);
        assertTrue(result.generated(FxTypes.PAYMENTS_RUNTIME).contains(
                "public static GraphDefinition<Payment, PaymentStatus, PaymentTransition> graph()"), orders);
    }

    /** The set builds each child's definition once, before its parents', and passes that very instance around. */
    @Test
    void theSetBuildsEachChildsDefinitionOnceBeforeItsParents() {
        Compilation.Result result = Compilation.compileTyped(billing());

        assertTrue(result.success(), result.describe());
        String set = result.generated(BILLING_RUNTIME);
        assertTrue(set.contains("public static Builder builder(Ledger ledger)"), set);
        String constructor = GeneratedLayout.codeLine(12);
        assertTrue(set.contains(constructor + "GraphDefinition<Payment, PaymentStatus, PaymentTransition> paymentsGraph"
                + " = PaymentsRuntime.graph();" + constructor + "GraphDefinition<Order, ReviewStatus, ReviewTransition>"
                + " reviewsGraph = ReviewsRuntime.graph();" + constructor + "this.bookingsBuilder ="
                + " StateMachines.from(BookingsRuntime.graph(paymentsGraph, ledger))\n"), set);
        assertTrue(set.contains("this.ordersBuilder = StateMachines.from(OrdersRuntime.graph(reviewsGraph,"
                + " paymentsGraph))"), set);
        assertTrue(set.contains("this.paymentsBuilder = StateMachines.from(paymentsGraph)"), set);
        assertTrue(set.contains("this.reviewsBuilder = StateMachines.from(reviewsGraph)"), set);
        assertEquals(1, set.split("PaymentsRuntime\\.graph\\(", -1).length - 1, set);
        assertFalse(set.contains("asyncTimeout"), set);
        String comment = GeneratedLayout.commentLine(9);
        assertTrue(set.contains(comment + "Bounds how deep a cascade may go, the root being at depth 0. The exit of"
                + " a sub-machine counts at its" + comment + "own depth: one level below the step that ended the child"
                + " or, when the child stood in a terminal" + comment + "state while its parent was still running the"
                + " step that entered the bound state, one level below that" + comment + "step. The default is 10, and"
                + " a value below 1 is refused.\n"), set);
    }

    /**
     * Booking a stay enters {@code DEPOSIT}, which starts the deposit; capturing it exits to {@code BALANCE} in the
     * same call, which starts the balance; capturing that one confirms the booking. The deposit finds its booking
     * through the static lookup, the balance through the instance one.
     */
    @Test
    void aBookingRunsBothPaymentsThroughTheirLookups() throws Exception {
        assertEquals("book APPLIED REQUESTED-BOOK->DEPOSIT starts DEPOSIT:PENDING"
                        + " | deposit APPLIED PENDING-CAPTURE->CAPTURED DEPOSIT-DEPOSIT_PAID->BALANCE"
                        + " starts BALANCE:PENDING"
                        + " | balance APPLIED PENDING-CAPTURE->CAPTURED BALANCE-BALANCE_PAID->CONFIRMED starts"
                        + " | CONFIRMED",
                run(billing(), """
                        Payment deposit = new Payment("deposit");
                        Payment balance = new Payment("balance");
                        Booking booking = new Booking("booking", deposit, balance);
                        BookingLookups.register(booking);
                        ledger.register(booking);
                        Outcome<Booking, BookingStatus, BookingTransition> booked = billing.bookings().book(booking);
                        Outcome<Payment, PaymentStatus, PaymentTransition> first = billing.payments().capture(deposit);
                        Outcome<Payment, PaymentStatus, PaymentTransition> second = billing.payments().capture(balance);
                        return "book " + describe(booked) + " | deposit " + describe(first) + " | balance "
                                + describe(second) + " | " + booking.status();
                        """));
    }

    /**
     * Submitting an order starts its review, a machine over the order itself; approving it exits to {@code PAYING},
     * which starts the payment; capturing the payment, which finds its order through a property, settles the order.
     */
    @Test
    void anOrderRunsItsReviewAndItsPaymentThroughProperties() throws Exception {
        assertEquals("submit APPLIED NEW-SUBMIT->REVIEW starts REVIEW:PENDING"
                        + " | approve APPLIED PENDING-APPROVE->APPROVED REVIEW-ACCEPT->PAYING starts PAYING:PENDING"
                        + " | capture APPLIED PENDING-CAPTURE->CAPTURED PAYING-SETTLE->SETTLED starts"
                        + " | SETTLED APPROVED CAPTURED",
                run(billing(), """
                        Payment payment = new Payment("payment");
                        Order order = new Order("order", payment);
                        Outcome<Order, OrderStatus, OrderTransition> submitted = billing.orders().submit(order);
                        Outcome<Order, ReviewStatus, ReviewTransition> approved = billing.reviews().approve(order);
                        Outcome<Payment, PaymentStatus, PaymentTransition> captured =
                                billing.payments().capture(payment);
                        return "submit " + describe(submitted) + " | approve " + describe(approved) + " | capture "
                                + describe(captured) + " | " + order.status() + " " + order.review() + " "
                                + payment.status();
                        """));
    }

    /**
     * A set built with {@code clock(clock)} and {@code recordTrail()} records the trail of a deposit's capture on that
     * clock: the capture, the exit it runs on its booking and the start of the balance that exit enters, in the order
     * the call took them.
     */
    @Test
    void aSetThatRecordsItsTrailListsTheExitAndTheStartACaptureRuns() throws Exception {
        assertEquals("PENDING-CAPTURE->CAPTURED@" + Fixtures.NOON + " DEPOSIT-DEPOSIT_PAID->BALANCE@" + Fixtures.NOON
                        + " BALANCE:PENDING@" + Fixtures.NOON,
                run(billing(), BuilderCall.FIXED_CLOCK_AND_TRAIL, """
                        Payment deposit = new Payment("deposit");
                        Booking booking = new Booking("booking", deposit, new Payment("balance"));
                        BookingLookups.register(booking);
                        ledger.register(booking);
                        billing.bookings().book(booking);
                        Outcome<Payment, PaymentStatus, PaymentTransition> captured =
                                billing.payments().capture(deposit);
                        StringBuilder text = new StringBuilder();
                        for (io.github.graphmaquina.api.FlowEntry entry : captured.flow().trail()) {
                            if (entry instanceof io.github.graphmaquina.api.FlowEntry.Hop hop) {
                                text.append(' ').append(hop.hop().from()).append('-')
                                        .append(hop.hop().transition()).append("->").append(hop.hop().to());
                            } else if (entry instanceof io.github.graphmaquina.api.FlowEntry.Start start) {
                                text.append(' ').append(start.start().node()).append(':')
                                        .append(start.start().initial());
                            }
                            text.append('@').append(entry.at());
                        }
                        return text.toString().strip();
                        """));
    }

    /** A deposit whose booking was cancelled is detached: its parent is no longer in {@code DEPOSIT}. */
    @Test
    void aPaymentWhoseBookingLeftTheBoundStateIsDetached() throws Exception {
        assertEquals("REJECTED DETACHED no parent holds it in DEPOSIT | CANCELLED PENDING",
                run(billing(), """
                        Payment deposit = new Payment("deposit");
                        Booking booking = new Booking("booking", deposit, new Payment("balance"));
                        BookingLookups.register(booking);
                        ledger.register(booking);
                        billing.bookings().book(booking);
                        billing.bookings().cancel(booking);
                        Outcome<Payment, PaymentStatus, PaymentTransition> captured =
                                billing.payments().capture(deposit);
                        Outcome.Rejected<?, ?, ?> rejected = (Outcome.Rejected<?, ?, ?>) captured;
                        return rejected.status() + " " + rejected.kind() + " " + rejected.reason().text() + " | "
                                + booking.status() + " " + deposit.status();
                        """));
    }

    /**
     * The exit {@code DEPOSIT_PAID} is asynchronous, so a call of {@code Payments}, synchronous itself, can run it:
     * the set gives {@code Payments} the shared timeout, as the registry requires, and accepts its own override. The
     * implicit work of {@code Reviews} is synchronous all the way, through the exit of its order and the exits of the
     * payment that exit enters, so it gets no timeout, and neither does {@code Orders}.
     */
    @Test
    void theSetTimesOutTheMachinesThatCanRunAnAsynchronousExit() throws Exception {
        Map<TypeName, String> sources = asynchronous();
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        String set = result.generated(BILLING_RUNTIME);
        assertTrue(set.contains("public static Builder builder(Duration asyncTimeout, BookingActions bookingActions,"
                + " Ledger ledger)"), set);
        String comment = GeneratedLayout.commentLine(9);
        assertTrue(set.contains(comment + "Overrides the shared timeout for one asynchronous machine: one whose own"
                + " graph has an asynchronous" + comment + "edge, or whose calls can run one implicitly, such as the"
                + " exit of a sub-machine.\n"), set);
        assertTrue(set.contains("bookingsBuilder.asyncTimeout(asyncTimeout);"), set);
        assertTrue(set.contains("paymentsBuilder.asyncTimeout(asyncTimeout);"), set);
        assertFalse(set.contains("ordersBuilder.asyncTimeout(asyncTimeout);"), set);
        assertFalse(set.contains("reviewsBuilder.asyncTimeout(asyncTimeout);"), set);

        assertEquals("PENDING-CAPTURE->CAPTURED DEPOSIT-DEPOSIT_PAID->BALANCE | BALANCE"
                        + " | Reviews is not an asynchronous machine of Billing"
                        + " | Orders is not an asynchronous machine of Billing",
                run(sources, BuilderCall.ASYNC_TIMEOUT, """
                        Payment deposit = new Payment("deposit");
                        Booking booking = new Booking("booking", deposit, new Payment("balance"));
                        BookingLookups.register(booking);
                        ledger.register(booking);
                        billing.bookings().book(booking);
                        Outcome<Payment, PaymentStatus, PaymentTransition> captured =
                                billing.payments().capture(deposit);
                        StringBuilder refusals = new StringBuilder();
                        List<Class<? extends Machine<?, ?, ?>>> machines = List.of(Reviews.class, Orders.class);
                        for (Class<? extends Machine<?, ?, ?>> machine : machines) {
                            try {
                                BillingRuntime.builder(Duration.ofSeconds(5), new BookingActions(), ledger)
                                        .asyncTimeout(machine, Duration.ofSeconds(1));
                                refusals.append(" | accepted ").append(machine.getSimpleName());
                            } catch (IllegalArgumentException refused) {
                                refusals.append(" | ").append(refused.getMessage());
                            }
                        }
                        return hops(captured).strip() + " | " + booking.status() + refusals;
                        """));
    }

    /**
     * The child reader of an order and the deposit lookup declare a checked exception, which the companion throws on
     * unchanged: entering {@code PAYING} through the exit of the review aborts with what the reader threw, and so does
     * the binding check of a payment, in which the lookup runs. Nothing is written.
     */
    @Test
    void aChildReaderOrALookupThatDeclaresACheckedExceptionAbortsTheCallCarryingIt() throws Exception {
        Map<TypeName, String> sources = billing();
        sources.put(FxTypes.ORDER, sources.get(FxTypes.ORDER).replace(
                "    @GraphProperty public Optional<Payment> payment() { return Optional.of(payment); }",
                "    public static final java.io.IOException FAILURE ="
                        + " new java.io.IOException(\"the store is down\");\n"
                        + "    @GraphProperty public Optional<Payment> payment() throws java.io.IOException {"
                        + " throw FAILURE; }"));
        sources.put(BOOKING_LOOKUPS_NAME, sources.get(BOOKING_LOOKUPS_NAME).replace(
                "    @GraphLookup public static Optional<Booking> depositOf(Payment payment) {\n" + DEPOSIT_FOUND,
                "    public static final java.io.IOException FAILURE ="
                        + " new java.io.IOException(\"the lookup is down\");\n"
                        + "    @GraphLookup public static Optional<Booking> depositOf(Payment payment)"
                        + " throws java.io.IOException {\n        throw FAILURE;"));

        assertEquals("approve aborted by it, REVIEW PENDING | capture aborted by it, PENDING",
                run(sources, """
                        Payment payment = new Payment("payment");
                        Order order = new Order("order", payment);
                        billing.orders().submit(order);
                        String approve;
                        try {
                            billing.reviews().approve(order);
                            approve = "applied";
                        } catch (TransitionAbortedException aborted) {
                            approve = aborted.getCause() == Order.FAILURE ? "aborted by it" : aborted.toString();
                        }
                        String capture;
                        try {
                            billing.payments().capture(payment);
                            capture = "applied";
                        } catch (TransitionAbortedException aborted) {
                            capture = aborted.getCause() == BookingLookups.FAILURE ? "aborted by it"
                                    : aborted.toString();
                        }
                        return "approve " + approve + ", " + order.status() + " " + order.review() + " | capture "
                                + capture + ", " + payment.status();
                        """));
    }

    /**
     * A lookup that returns null instead of an Optional breaks its contract: the binding check of the payment aborts
     * with the same text as a parentOf of the DSL, naming the binding, and nothing is written.
     */
    @Test
    void aLookupThatReturnsNullAbortsTheCallNamingTheBinding() throws Exception {
        Map<TypeName, String> sources = billing();
        sources.put(BOOKING_LOOKUPS_NAME, sources.get(BOOKING_LOOKUPS_NAME).replace(
                DEPOSIT_FOUND, "        return null;"));

        assertEquals("transition aborted in Payment/PaymentStatus PENDING -CAPTURE-> ?: the parentOf of"
                        + " Booking/BookingStatus.DEPOSIT returned null | PENDING",
                run(sources, """
                        Payment payment = new Payment("payment");
                        try {
                            billing.payments().capture(payment);
                            return "applied";
                        } catch (TransitionAbortedException aborted) {
                            return aborted.getMessage() + " | " + payment.status();
                        }
                        """));
    }

    /** A graph method of the facade with the parameters of the companion's own is refused as SG504. */
    @Test
    void sg504AGraphMethodWithTheDefinitionsTheCompanionTakes() {
        Map<TypeName, String> sources = billing();
        sources.put(FxTypes.BOOKINGS, sources.get(FxTypes.BOOKINGS).replace(
                FacadeTexts.BOOK_LINE, FacadeTexts.BOOK_LINE
                        + "    default String graph(io.github.graphmaquina.api.GraphDefinition<Payment, PaymentStatus,"
                        + " PaymentTransition> payments, Ledger ledger) { return \"bookings\"; }\n"
                        + "    default String graph(Ledger ledger) { return \"overload\"; }\n"));
        String submit = "    Outcome<Order, OrderStatus, OrderTransition> submit(Order order);\n";
        sources.put(ORDERS_NAME, sources.get(ORDERS_NAME).replace(
                submit, submit
                        + "    default String graph(io.github.graphmaquina.api.GraphDefinition<?, ?, ?> reviews,"
                        + " io.github.graphmaquina.api.GraphDefinition<?, ?, ?> payments) { return \"orders\"; }\n"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG504
                + "] graph(GraphDefinition, Ledger) is the static graph(GraphDefinition, Ledger)"
                        + " the generated BookingsRuntime declares, which takes the definition of each machine it binds"
                        + " as a sub-machine, then every class with instance members the machine binds: give the method"
                        + " another name",
                "[" + DiagnosticCode.SG504
                        + "] graph(GraphDefinition, GraphDefinition) is the static graph(GraphDefinition,"
                        + " GraphDefinition) the generated OrdersRuntime declares, which takes the definition of each"
                        + " machine it binds as a sub-machine: give the method another name"), result.errors(),
                result.describe());
    }

    /** A lookup on an instance host is a dependency of the set's builder, so its signature takes that host. */
    @Test
    void sg510ABuilderMethodWithTheLookupHostTheCompanionTakes() {
        Map<TypeName, String> sources = billing();
        sources.put(BILLING_NAME, sources.get(BILLING_NAME).replace(FacadeTexts.REVIEWS_ACCESSOR,
                FacadeTexts.REVIEWS_ACCESSOR + "    default String builder(Ledger ledger) { return \"billing\"; }\n"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG510
                + "] builder(Ledger) is the static builder(Ledger) the generated BillingRuntime"
                + " declares, which takes every class with instance members the set's machines use: give the method"
                + " another name"), result.errors(), result.describe());
    }

    /** A caller's own entry starts a terminal-initial grandchild and must bound its asynchronous exit. */
    @Test
    void anOwnEntryInstallsAndOverridesTheInitialDescendantsTimeout() throws Exception {
        assertEquals(LATE_DESCENDANT, runInitialDescendants(Entry.OWN));
    }

    /** An implicit parent exit that enters another binding must also bound its terminal-initial descendants. */
    @Test
    void anImplicitEnteredBindingInstallsAndOverridesTheInitialDescendantsTimeout() throws Exception {
        assertEquals(LATE_DESCENDANT, runInitialDescendants(Entry.IMPLICIT));
    }

    /** Unrelated asynchronous child work behind a nonterminal initial state does not make the root asynchronous. */
    @Test
    void aNonterminalInitialDescendantDoesNotInstallAnUnrelatedTimeout() throws Exception {
        Map<TypeName, String> sources = initialDescendants(false);
        sources.put(FxTypes.SCENARIO, descendantScenario("""
                    try {
                        FlowsRuntime.builder(Duration.ofSeconds(5), actions)
                                .asyncTimeout(Root.class, Duration.ofMillis(30));
                        return "accepted";
                    } catch (IllegalArgumentException refused) {
                        try (Flows flows = FlowsRuntime.builder(Duration.ofSeconds(5), actions).build()) {
                            Flow entity = new Flow();
                            Outcome<Flow, RootState, RootId> applied = flows.root().async(
                                    () -> flows.root().enter(entity)).get(2, TimeUnit.SECONDS);
                            return refused.getMessage() + " | " + applied.status() + " " + entity.root()
                                    + " " + entity.mid() + " " + entity.leaf() + " " + actions.calls;
                        }
                    }
                    """));
        assertEquals("Root is not an asynchronous machine of Flows | APPLIED BOUND WAIT OPEN 0",
                execute(sources));
    }

    /** Qualified facade identity keeps equal display labels from hiding the second parent's asynchronous exit. */
    @Test
    void equalSimpleParentLabelsKeepTheirDistinctQualifiedAsynchronousExits() throws Exception {
        Map<TypeName, String> sources = qualifiedParents();
        assertEquals("true APPLIED DONE DONE 1", execute(sources));
    }

    /** Runs {@code entry}, whose descendants end at once, through a finite root timeout, with a bounded outer wait. */
    private static Object runInitialDescendants(Entry entry) throws Exception {
        Map<TypeName, String> sources = initialDescendants(true);
        sources.put(FxTypes.SCENARIO, descendantScenario("""
                    try (Flows defaults = FlowsRuntime.builder(Duration.ofSeconds(5), actions).build()) {
                        defaults.root().definition();
                    }
                    try (Flows flows = FlowsRuntime.builder(Duration.ofSeconds(5), actions)
                            .asyncTimeout(%s.class, Duration.ofMillis(30)).build()) {
                        Flow entity = new Flow();
                        try {
                            flows.%s().async(() -> flows.%s().%s(entity)).get(2, TimeUnit.SECONDS);
                            return "applied";
                        } catch (ExecutionException failed) {
                            TransitionAbortedException aborted = (TransitionAbortedException) failed.getCause();
                            return aborted.phase() + " " + aborted.statesWritten() + " "
                                    + aborted.getCause().getClass().getSimpleName() + " " + entity.root() + " "
                                    + entity.mid() + " " + entity.leaf() + " " + entity.starter() + " " + entity.writes
                                    + " " + actions.pending.isDone() + " " + actions.pending.isCancelled()
                                    + " " + actions.calls;
                        } finally {
                            actions.pending.complete(ActionOutcome.ok());
                        }
                    }
                    """.formatted(entry.caller.facade, entry.accessor, entry.accessor, entry.operation)));
        return execute(sources);
    }

    /** Compiles and executes a fixture whose scenario uses bounded waits for every unfinished operation. */
    private static Object execute(Map<TypeName, String> sources) throws Exception {
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        return result.run(FxTypes.SCENARIO);
    }

    /** Source of the bounded initial-descendant scenario, with a fresh unresolved action stage. */
    private static String descendantScenario(String body) {
        return """
                package fx;
                import io.github.graphmaquina.api.*;
                import io.github.graphmaquina.error.TransitionAbortedException;
                import java.time.Duration;
                import java.util.concurrent.ExecutionException;
                import java.util.concurrent.TimeUnit;
                /** Executes the generated initial-descendant fixture with bounded waits. */
                public final class Scenario {
                    public static Object run() throws Exception {
                        Actions actions = new Actions();
                %s
                    }
                }
                """.formatted(body.indent(8).stripTrailing());
    }

    /** A synchronous root and starter that can reach the intermediate child's asynchronous initial-descendant exit. */
    private static Map<TypeName, String> initialDescendants(boolean terminal) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putDescendantEnums(sources);
        putDescendantEntityAndHost(sources);
        putDescendantParents(sources);
        putFiniteDescendants(sources, terminal);
        sources.put(FxTypes.FLOWS, """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                /** Set deliberately declaring parents before children. */
                @StateGraphs
                public interface Flows extends Machines {
                    Root root();
                    Mid mid();
                    Leaf leaf();
                    Starter starter();
                }
                """);
        return sources;
    }

    /** The states and the identifiers of the four machines of {@link #initialDescendants}. */
    private static void putDescendantEnums(Map<TypeName, String> sources) {
        for (Descendant machine : Descendant.values()) {
            TypeName states = Fixtures.FX.type(new SimpleName(machine.facade.value() + STATE_ENUM));
            sources.put(states, EnumSources.states(states, machine.states));
            TypeName ids = Fixtures.FX.type(new SimpleName(machine.facade.value() + ID_ENUM));
            sources.put(ids, EnumSources.transitions(ids, machine.ids));
        }
    }

    /** The entity the four machines share, and the host whose action stays unresolved. */
    private static void putDescendantEntityAndHost(Map<TypeName, String> sources) {
        sources.put(FxTypes.FLOW, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                /** Shared entity with independently writable states for the descendant fixture. */
                public final class Flow {
                    @GraphProperty private RootState root = RootState.OPEN;
                    @GraphProperty private MidState mid = MidState.WAIT;
                    @GraphProperty private LeafState leaf = LeafState.OPEN;
                    @GraphProperty private StarterState starter = StarterState.OPEN;
                    public int writes;
                    @GraphProperty public String id() { return "flow"; }
                    public RootState root() { return root; }
                    public void root(RootState state) { root = state; writes++; }
                    public MidState mid() { return mid; }
                    public void mid(MidState state) { mid = state; writes++; }
                    public LeafState leaf() { return leaf; }
                    public void leaf(LeafState state) { leaf = state; writes++; }
                    public StarterState starter() { return starter; }
                    public void starter(StarterState state) { starter = state; writes++; }
                }
                """);
        sources.put(FxTypes.ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.*;
                import java.util.concurrent.*;
                /** Unresolved descendant action whose stage remains owned by the application. */
                public final class Actions {
                    public final CompletableFuture<ActionOutcome> pending = new CompletableFuture<>();
                    public int calls;
                    @GraphAction public CompletionStage<ActionOutcome> waitForExit(
                            TransitionContext<Flow, MidState, MidId> context) {
                        calls++;
                        return pending;
                    }
                }
                """);
    }

    /** The root, which starts the intermediate child, and the intermediate child, which starts the leaf. */
    private static void putDescendantParents(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.Root"), """
                package fx;
                import io.github.graphmaquina.annotation.*;
                import io.github.graphmaquina.api.*;
                import static fx.RootState.*;
                import static fx.RootId.*;
                /** Root whose own entry and implicit starter exit start the intermediate child. */
                @GenerateGraphApi(reasons = Refusal.class)
                @GraphPeers({Mid.class, Starter.class})
                @RootGraph.Definition(initial = OPEN, terminals = DONE, state = FlowRefs.Root.class,
                    id = FlowRefs.Id.class)
                @RootGraph.StatePolicy(state = OPEN, otherwise = Refusal.STARTER_ENTERED_OR_FINISHED)
                @RootGraph.StatePolicy(state = BOUND, otherwise = Refusal.CHILD_DECIDES)
                @RootGraph.Transition(id = ACCEPT, from = OPEN, to = BOUND)
                @RootGraph.Transition(id = FINISH, from = BOUND, to = DONE)
                @RootStarter.Submachine(state = OPEN,
                    exits = @RootStarter.Exit(on = StarterState.DONE, transition = ACCEPT))
                @RootMid.Submachine(state = BOUND,
                    exits = @RootMid.Exit(on = MidState.DONE, transition = FINISH))
                public interface Root extends Machine<Flow, RootState, RootId> {
                    @RootGraph.Transition(id = ENTER, from = OPEN, to = BOUND)
                    Outcome<Flow, RootState, RootId> enter(Flow entity);
                }
                """);
        sources.put(new TypeName("fx.Mid"), """
                package fx;
                import io.github.graphmaquina.annotation.*;
                import io.github.graphmaquina.api.*;
                import static fx.MidState.*;
                import static fx.MidId.*;
                /** Intermediate child whose exit is selected by its terminal-initial leaf. */
                @GenerateGraphApi(reasons = Refusal.class)
                @GraphPeers(Leaf.class)
                @MidGraph.Definition(initial = WAIT, terminals = DONE, state = FlowRefs.Mid.class,
                    id = FlowRefs.Id.class)
                @MidGraph.StatePolicy(state = WAIT, otherwise = Refusal.LEAF_DECIDES)
                @MidGraph.Transition(id = FINISH, from = WAIT, to = DONE, action = ActionsRefs.WaitForExit.class)
                @MidLeaf.Submachine(state = WAIT,
                    exits = @MidLeaf.Exit(on = LeafState.DONE, transition = FINISH))
                public interface Mid extends Machine<Flow, MidState, MidId> { }
                """);
    }

    /** The leaf and the starter, children that finish at once; with {@code terminal} the leaf begins finished. */
    private static void putFiniteDescendants(Map<TypeName, String> sources, boolean terminal) {
        for (Descendant machine : List.of(Descendant.LEAF, Descendant.STARTER)) {
            StateName initial = machine == Descendant.LEAF && terminal ? DONE : OPEN;
            sources.put(Fixtures.FX.type(machine.facade), """
                    package fx;
                    import io.github.graphmaquina.annotation.*;
                    import io.github.graphmaquina.api.*;
                    import static fx.%1$sState.*;
                    import static fx.%1$sId.*;
                    /** Finite child of the initial-descendant fixture. */
                    @GenerateGraphApi(reasons = Refusal.class)
                    @%1$sGraph.Definition(initial = %2$s, terminals = DONE, state = FlowRefs.%1$s.class,
                        id = FlowRefs.Id.class)
                    @%1$sGraph.StatePolicy(state = OPEN, otherwise = Refusal.FINISH)
                    public interface %1$s extends Machine<Flow, %1$sState, %1$sId> {
                        @%1$sGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                        Outcome<Flow, %1$sState, %1$sId> finish(Flow entity);
                    }
                    """.formatted(machine.facade, initial));
        }
        if (terminal) {
            sources.put(new TypeName("fx.LeafState"), "package fx;\n/** Terminal-initial leaf state. */\n"
                    + "public enum LeafState { DONE }\n");
            sources.put(FxTypes.FLOW, sources.get(FxTypes.FLOW).replace("LeafState.OPEN", "LeafState.DONE"));
            sources.put(LEAF_FACADE, sources.get(LEAF_FACADE)
                    .replace("@LeafGraph.StatePolicy(state = OPEN, otherwise = Refusal.FINISH)\n", "")
                    .replace("    @LeafGraph.Transition(id = FINISH, from = OPEN, to = DONE)\n"
                            + "    Outcome<Flow, LeafState, LeafId> finish(Flow entity);\n", ""));
        }
    }

    /** Two distinct qualified parents have equal simple entity/state/id names but distinct exit semantics. */
    private static Map<TypeName, String> qualifiedParents() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putSharedChild(sources);
        for (QualifiedParent parent : QualifiedParent.values()) {
            putParentDomain(sources, parent);
            putParentMachine(sources, parent);
        }
        sources.put(FxTypes.ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.*;
                import java.util.concurrent.*;
                /** Completed asynchronous exit of only the second qualified parent. */
                public final class Actions {
                    public int calls;
                    @GraphAction public CompletionStage<ActionOutcome> finish(
                            TransitionContext<fx.b.Entity, fx.b.State, fx.b.Id> context) {
                        calls++;
                        return CompletableFuture.completedFuture(ActionOutcome.ok());
                    }
                }
                """);
        sources.put(FxTypes.FLOWS, """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                /** Set whose first equal-label exit is synchronous and second is asynchronous. */
                @StateGraphs
                public interface Flows extends Machines {
                    fx.a.Parents first();
                    fx.b.Parents second();
                    Children children();
                }
                """);
        putQualifiedScenario(sources);
        return sources;
    }

    /** The synchronous child both qualified parents share, and its entity. */
    private static void putSharedChild(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.ChildState"),
                "package fx;\n/** Child states. */\npublic enum ChildState { OPEN, DONE }\n");
        sources.put(new TypeName("fx.ChildId"),
                "package fx;\n/** Child identifiers. */\npublic enum ChildId { FINISH }\n");
        sources.put(new TypeName("fx.Child"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;
                /** Child claimed only by the second qualified parent. */
                public final class Child {
                    @GraphProperty private ChildState state = ChildState.OPEN;
                    public Optional<fx.a.Entity> first = Optional.empty();
                    public Optional<fx.b.Entity> second = Optional.empty();
                    @GraphProperty public String id() { return "child"; }
                    public ChildState state() { return state; }
                    public void state(ChildState value) { state = value; }
                }
                """);
        sources.put(new TypeName("fx.Children"), """
                package fx;
                import io.github.graphmaquina.annotation.*;
                import io.github.graphmaquina.api.*;
                import static fx.ChildState.*;
                import static fx.ChildId.*;
                /** Shared synchronous child of two distinct qualified parents. */
                @GenerateGraphApi(reasons = Refusal.class)
                @ChildrenGraph.Definition(initial = OPEN, terminals = DONE, state = ChildRefs.State.class,
                    id = ChildRefs.Id.class)
                @ChildrenGraph.StatePolicy(state = OPEN, otherwise = Refusal.FINISH)
                public interface Children extends Machine<Child, ChildState, ChildId> {
                    @ChildrenGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                    Outcome<Child, ChildState, ChildId> finish(Child child);
                }
                """);
    }

    /** The states, the identifiers, the entity and the lookup of {@code parent}, in its package. */
    private static void putParentDomain(Map<TypeName, String> sources, QualifiedParent parent) {
        sources.put(parent.home.type(STATE_ENUM), Fixtures.declaring(parent.home)
                + "/** Parent states with equal simple names. */\npublic enum State { BOUND, DONE }\n");
        sources.put(parent.home.type(ID_ENUM), Fixtures.declaring(parent.home)
                + "/** Parent identifiers with equal simple names. */\npublic enum Id { FINISH }\n");
        sources.put(parent.home.type(new SimpleName("Entity")), """
                package %s;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;
                /** Parent entity with the same simple name in each package. */
                public final class Entity {
                    @GraphProperty private State state = State.BOUND;
                    private final fx.Child child;
                    public Entity(fx.Child child) { this.child = child; }
                    @GraphProperty public String id() { return "parent"; }
                    public State state() { return state; }
                    public void state(State value) { state = value; }
                    @GraphProperty public Optional<fx.Child> child() { return Optional.of(child); }
                }
                """.formatted(parent.home));
        sources.put(parent.home.type(new SimpleName("Lookups")), """
                package %s;
                import io.github.graphmaquina.annotation.GraphLookup;
                import java.util.Optional;
                /** Qualified inverse lookup for one parent's binding. */
                public final class Lookups {
                    @GraphLookup public static Optional<Entity> parent(fx.Child child) { return child.%s; }
                }
                """.formatted(parent.home, parent.field));
    }

    /** The machine of {@code parent}, in its package; the second parent runs an asynchronous exit. */
    private static void putParentMachine(Map<TypeName, String> sources, QualifiedParent parent) {
        sources.put(parent.home.type(new SimpleName("Parents")), """
                package %s;
                import fx.Children;
                import io.github.graphmaquina.annotation.*;
                import io.github.graphmaquina.api.*;
                import static %s.State.*;
                import static %s.Id.*;
                /** Qualified parent whose shared label must not define semantic edge identity. */
                @GenerateGraphApi(reasons = fx.Refusal.class)
                @GraphPeers(Children.class)
                @ParentsGraph.Definition(initial = BOUND, terminals = DONE, state = EntityRefs.State.class,
                    id = EntityRefs.Id.class)
                @ParentsGraph.StatePolicy(state = BOUND, otherwise = fx.Refusal.CHILD_DECIDES)
                @ParentsGraph.Transition(id = FINISH, from = BOUND, to = DONE%s)
                @ParentsChildren.Submachine(state = BOUND, child = EntityRefs.Child.class,
                    parentLookup = LookupsRefs.Parent.class,
                    exits = @ParentsChildren.Exit(on = fx.ChildState.DONE, transition = FINISH))
                public interface Parents extends Machine<Entity, State, Id> { }
                """.formatted(parent.home, parent.home, parent.home, parent.exitAction));
    }

    /** The scenario that runs the second parent's asynchronous exit through its synchronous child. */
    private static void putQualifiedScenario(Map<TypeName, String> sources) {
        sources.put(FxTypes.SCENARIO, """
                package fx;
                import io.github.graphmaquina.api.*;
                import java.time.Duration;
                import java.util.Optional;
                import java.util.concurrent.TimeUnit;
                /** Executes the second qualified parent's asynchronous exit through its synchronous child. */
                public final class Scenario {
                    public static Object run() throws Exception {
                        Actions actions = new Actions();
                        try (Flows flows = FlowsRuntime.builder(Duration.ofSeconds(5), actions)
                                .asyncTimeout(Children.class, Duration.ofSeconds(1)).build()) {
                            Child child = new Child();
                            fx.b.Entity parent = new fx.b.Entity(child);
                            child.second = Optional.of(parent);
                            Outcome<Child, ChildState, ChildId> outcome = flows.children().async(
                                    () -> flows.children().finish(child)).get(2, TimeUnit.SECONDS);
                            boolean equalLabels = flows.first().definition().key().toString().equals(
                                    flows.second().definition().key().toString());
                            return equalLabels + " " + outcome.status() + " " + child.state() + " "
                                    + parent.state() + " " + actions.calls;
                        }
                    }
                }
                """);
    }

    /** The same scenario over the set built with nothing but the ledger. */
    private static Object run(Map<TypeName, String> sources, String body) throws Exception {
        return run(sources, BuilderCall.LEDGER_ALONE, body);
    }

    /**
     * Compiles {@code sources} with a scenario whose {@code run()} builds the set with {@code builder} over a new
     * {@code ledger}, runs {@code body} and returns what it returns.
     */
    private static Object run(Map<TypeName, String> sources, BuilderCall builder, String body) throws Exception {
        sources.put(FxTypes.SCENARIO, """
                package fx;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import io.github.graphmaquina.api.SubmachineStart;
                import io.github.graphmaquina.api.TransitionRecord;
                import io.github.graphmaquina.error.TransitionAbortedException;
                import java.time.Duration;
                import java.util.List;
                /** Scenario of the billing fixture. */
                public final class Scenario {
                    public static Object run() {
                        Ledger ledger = new Ledger();
                        try (Billing billing = BillingRuntime.%s.build()) {
                %s
                        }
                    }
                    static String describe(Outcome<?, ?, ?> outcome) {
                        return outcome.status() + hops(outcome) + " starts" + starts(outcome);
                    }
                    static String hops(Outcome<?, ?, ?> outcome) {
                        StringBuilder text = new StringBuilder();
                        for (TransitionRecord<?, ?, ?> hop : outcome.records()) {
                            text.append(' ').append(hop.from()).append('-').append(hop.transition()).append("->")
                                    .append(hop.to());
                        }
                        return text.toString();
                    }
                    static String starts(Outcome<?, ?, ?> outcome) {
                        StringBuilder text = new StringBuilder();
                        for (SubmachineStart<?, ?, ?> start : outcome.starts()) {
                            text.append(' ').append(start.node()).append(':').append(start.initial());
                        }
                        return text.toString();
                    }
                }
                """.formatted(builder.source, body.indent(12).stripTrailing()));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        return result.run(FxTypes.SCENARIO);
    }

    /**
     * {@link #billing()} whose exit {@code DEPOSIT_PAID} runs an asynchronous action of {@code BookingActions}, an
     * instance host.
     */
    private static Map<TypeName, String> asynchronous() {
        Map<TypeName, String> sources = billing();
        sources.put(new TypeName("fx.BookingActions"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                import java.util.concurrent.CompletableFuture;
                import java.util.concurrent.CompletionStage;
                /** BookingActions of the billing fixture. */
                public final class BookingActions {
                    @GraphAction public CompletionStage<ActionOutcome> confirm(
                            TransitionContext<Booking, BookingStatus, BookingTransition> context) {
                        return CompletableFuture.supplyAsync(ActionOutcome::ok);
                    }
                }
                """);
        sources.put(FxTypes.BOOKINGS, sources.get(FxTypes.BOOKINGS).replace(
                "@BookingsGraph.Transition(id = DEPOSIT_PAID, from = DEPOSIT, to = BALANCE)",
                "@BookingsGraph.Transition(id = DEPOSIT_PAID, from = DEPOSIT, to = BALANCE,"
                        + " action = BookingActionsRefs.Confirm.class)"));
        return sources;
    }

    /**
     * Four machines in package {@code fx} and the set {@code Billing} that holds them, the children declared after
     * their parents.
     */
    static Map<TypeName, String> billing() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(new TypeName("fx.PaymentStatus"), "package fx;\n/** PaymentStatus of the billing fixture. */\n"
                + "public enum PaymentStatus { PENDING, CAPTURED, DECLINED }\n");
        sources.put(new TypeName("fx.PaymentTransition"),
                "package fx;\n/** PaymentTransition of the billing fixture. */\n"
                + "public enum PaymentTransition { CAPTURE, DECLINE }\n");
        sources.put(FxTypes.BOOKING_STATUS, "package fx;\n/** BookingStatus of the billing fixture. */\n"
                + "public enum BookingStatus { REQUESTED, DEPOSIT, BALANCE, CONFIRMED, CANCELLED }\n");
        sources.put(FxTypes.BOOKING_TRANSITION,
                "package fx;\n/** BookingTransition of the billing fixture. */\n"
                + "public enum BookingTransition { BOOK, DEPOSIT_PAID, BALANCE_PAID, DECLINE, CANCEL }\n");
        sources.put(new TypeName("fx.OrderStatus"), "package fx;\n/** OrderStatus of the billing fixture. */\n"
                + "public enum OrderStatus { NEW, REVIEW, PAYING, SETTLED, UNPAID }\n");
        sources.put(new TypeName("fx.OrderTransition"), "package fx;\n/** OrderTransition of the billing fixture. */\n"
                + "public enum OrderTransition { SUBMIT, ACCEPT, SETTLE, FAIL }\n");
        sources.put(FxTypes.REVIEW_STATUS, "package fx;\n/** ReviewStatus of the billing fixture. */\n"
                + "public enum ReviewStatus { PENDING, APPROVED }\n");
        sources.put(FxTypes.REVIEW_TRANSITION, "package fx;\n/** ReviewTransition of the billing fixture. */\n"
                + "public enum ReviewTransition { APPROVE }\n");
        sources.put(FxTypes.PAYMENT, PAYMENT);
        sources.put(new TypeName("fx.Booking"), BOOKING);
        sources.put(FxTypes.ORDER, ORDER);
        sources.put(BOOKING_LOOKUPS_NAME, BOOKING_LOOKUPS);
        sources.put(FxTypes.LEDGER, LEDGER);
        sources.put(FxTypes.PAYMENTS, PAYMENTS);
        sources.put(FxTypes.BOOKINGS, BOOKINGS);
        sources.put(FxTypes.REVIEWS, REVIEWS);
        sources.put(ORDERS_NAME, ORDERS);
        sources.put(BILLING_NAME, BILLING);
        return sources;
    }
}
