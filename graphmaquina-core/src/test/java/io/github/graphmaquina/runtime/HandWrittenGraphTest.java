package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.Billing.BOOKINGS;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.runtime.GivenReasons.CARD_DECLINED;
import static io.github.graphmaquina.runtime.GivenReasons.STOPPED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.error.EligibilityCheckException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Billing;
import io.github.graphmaquina.fixtures.Billing.Booking;
import io.github.graphmaquina.fixtures.Billing.BookingStatus;
import io.github.graphmaquina.fixtures.Billing.BookingTransition;
import io.github.graphmaquina.fixtures.Billing.Payment;
import io.github.graphmaquina.fixtures.Billing.PaymentStatus;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocGraphs;
import io.github.graphmaquina.fixtures.DocMachines;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.HandWrittenGraph;
import io.github.graphmaquina.fixtures.Sneaky;
import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Graphs written by hand that answer what the DSL never does, which the runtime does not validate: the call or the
 * check that meets such an answer fails, naming what it knew by then, and writes nothing.
 */
class HandWrittenGraphTest {

    private final Billing billing = new Billing();

    /** Bookings over {@code graph}, which binds the payments of {@link #billing}. */
    private StateMachine<Booking, BookingStatus, BookingTransition> bookings(
            GraphDefinition<Booking, BookingStatus, BookingTransition> graph) {
        return MachineRegistry.builder().add(billing.paymentMachine())
                .add(StateMachines.from(graph).state(Booking::status, Booking::setStatus).identity(Booking::id))
                .build().of(BOOKINGS);
    }

    /** An edge of the risk machine, passed off as an edge of any other. */
    @SuppressWarnings("unchecked")
    private <E, S extends Enum<S>, T extends Enum<T>> List<TransitionSpec<E, S, T>> foreignEdge() {
        TransitionSpec<?, ?, ?> clear = billing.risks.transitions().get(0);
        return List.of((TransitionSpec<E, S, T>) clear);
    }

    /**
     * An automatic edge of another catalogue is refused before the entity is read for it, whether the machine binds
     * sub-machines or not: the abort names no state, and its cause names the identifier and the catalogue expected.
     */
    @Test
    void anAutomaticEdgeOfAnotherCatalogueAbortsTheAdvanceBeforeItsStepReadsTheEntity() {
        StateMachine<Doc, DocStatus, DocTransition> docs = DocMachines.registry(
                new HandWrittenGraph<>(DocGraphs.plain()) {
                    @Override
                    public List<TransitionSpec<Doc, DocStatus, DocTransition>> automaticFrom(DocStatus state) {
                        return foreignEdge();
                    }
                }).of(DOCS);
        TransitionAbortedException unbound = assertThrows(TransitionAbortedException.class,
                () -> docs.advance(new Doc(1, DocStatus.DRAFT)));
        assertInstanceOf(IllegalArgumentException.class, unbound.getCause());
        assertEquals("transition must belong to " + DocTransition.class.getName() + ": CLEAR",
                unbound.getCause().getMessage());
        assertEquals(Optional.empty(), unbound.from());
        StateMachine<Booking, BookingStatus, BookingTransition> bookings = bookings(
                new HandWrittenGraph<>(billing.bookings) {
                    @Override
                    public List<TransitionSpec<Booking, BookingStatus, BookingTransition>> automaticFrom(
                            BookingStatus state) {
                        return foreignEdge();
                    }
                });
        TransitionAbortedException bound = assertThrows(TransitionAbortedException.class,
                () -> bookings.advance(new Booking(1, BookingStatus.REQUESTED)));
        assertInstanceOf(IllegalArgumentException.class, bound.getCause());
        assertEquals("transition must belong to " + BookingTransition.class.getName() + ": CLEAR",
                bound.getCause().getMessage());
        assertEquals(Optional.empty(), bound.from());
    }

    /**
     * The root step of a machine that binds sub-machines, whose graph finds no edge for the failure route it declared:
     * the abort names the state the step read and the edge it had selected.
     */
    @Test
    void aStepOfAMachineWithBindingsThatCannotTakeItsRouteAbortsNamingTheEdgeItSelected() {
        billing.bookingActions.behaviour = (TransitionContext<Booking, BookingStatus, BookingTransition> ctx) ->
                ActionOutcome.failed(CARD_DECLINED);
        StateMachine<Booking, BookingStatus, BookingTransition> bookings = bookings(
                new HandWrittenGraph<>(billing.bookings) {
                    @Override
                    public Optional<TransitionSpec<Booking, BookingStatus, BookingTransition>> findTransition(
                            BookingStatus from, BookingTransition transition) {
                        return transition == BookingTransition.BOOK ? Optional.empty()
                                : super.findTransition(from, transition);
                    }
                });
        Booking booking = new Booking(1, BookingStatus.REQUESTED)
                .attachBalance(new Payment(1, PaymentStatus.AUTHORIZING));
        TransitionAbortedException abort = assertThrows(TransitionAbortedException.class,
                () -> bookings.execute(booking, BookingTransition.PAY_IN_FULL));
        assertInstanceOf(NoSuchElementException.class, abort.getCause());
        assertEquals(CallPhase.ACTION, abort.phase());
        assertEquals(Optional.of(BookingStatus.REQUESTED), abort.from());
        assertEquals(Optional.of(BookingTransition.PAY_IN_FULL), abort.transition());
        assertEquals(Optional.of(BookingStatus.BALANCE), abort.to());
        assertEquals(BookingStatus.REQUESTED, booking.status());
    }

    /** A graph whose lookup of an edge is interrupted fails the check, which leaves the thread interrupted. */
    @Test
    void anInterruptedEdgeLookupFailsTheCheckAndLeavesTheThreadInterrupted() {
        InterruptedException interrupted = new InterruptedException(STOPPED);
        StateMachine<Doc, DocStatus, DocTransition> docs = DocMachines.registry(
                new HandWrittenGraph<>(DocGraphs.plain()) {
                    @Override
                    public Optional<TransitionSpec<Doc, DocStatus, DocTransition>> findTransition(
                            DocStatus from, DocTransition transition) {
                        throw Sneaky.raise(interrupted);
                    }
                }).of(DOCS);
        EligibilityCheckException failed = assertThrows(EligibilityCheckException.class,
                () -> docs.eligibility(new Doc(1, DocStatus.DRAFT), DocTransition.SUBMIT));
        assertTrue(Thread.interrupted());
        assertSame(interrupted, failed.getCause());
    }

    /** A call whose edge lookup throws a checked exception names the state it read, as for any other exception. */
    @Test
    void anEdgeLookupThatThrowsACheckedExceptionAbortsNamingTheStateItWasAskedFor() {
        IOException unread = new IOException("no edge table");
        StateMachine<Doc, DocStatus, DocTransition> docs = DocMachines.registry(
                new HandWrittenGraph<>(DocGraphs.plain()) {
                    @Override
                    public Optional<TransitionSpec<Doc, DocStatus, DocTransition>> findTransition(
                            DocStatus from, DocTransition transition) {
                        throw Sneaky.raise(unread);
                    }
                }).of(DOCS);
        TransitionAbortedException abort = assertThrows(TransitionAbortedException.class,
                () -> docs.execute(new Doc(1, DocStatus.DRAFT), DocTransition.SUBMIT));
        assertSame(unread, abort.getCause());
        assertEquals(Optional.of(DocStatus.DRAFT), abort.from());
    }
}
