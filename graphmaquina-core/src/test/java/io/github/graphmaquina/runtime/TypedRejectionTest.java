package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.Billing.BOOKINGS;
import static io.github.graphmaquina.fixtures.Billing.PAYMENTS;
import static io.github.graphmaquina.fixtures.DocParts.READY_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.REMOTE_GUARD;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedTexts.ARCHIVED_IS_TERMINAL;
import static io.github.graphmaquina.fixtures.SharedTexts.DEPOSIT_PAID_RESERVED;
import static io.github.graphmaquina.fixtures.SharedTexts.NOT_HELD_BY_A_BOOKING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.FlowEntry;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionDetail;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.fixtures.Billing;
import io.github.graphmaquina.fixtures.Billing.Booking;
import io.github.graphmaquina.fixtures.Billing.BookingStatus;
import io.github.graphmaquina.fixtures.Billing.BookingTransition;
import io.github.graphmaquina.fixtures.Billing.Payment;
import io.github.graphmaquina.fixtures.Billing.PaymentStatus;
import io.github.graphmaquina.fixtures.Billing.PaymentTransition;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/**
 * A caller reads the reason of a refusal as the constant that a policy, a rejection or a guard gave, and the detail of
 * a guard's as the record it returned, whichever way it asks: from the outcome, from a check, from the rejections of a
 * choice and from the call's trail. A refusal that the library words has no constant, and its text is in the
 * explanation.
 */
class TypedRejectionTest {

    /** The reasons of the machine: one per source of a refusal of a draft, and that of the other states. */
    private enum Refused implements RejectionReason { UNTITLED, LEASED, UNREVIEWED, STILL_A_DRAFT, NOT_A_DRAFT }

    /** What a guard adds to its reason. */
    private record Counted(Refused reason, int count) implements RejectionDetail<Refused> { }

    /** A detail that no guard gives. */
    private record Unused(Refused reason) implements RejectionDetail<Refused> { }

    /**
     * What a test asks of a draft: the synchronous guard of SUBMIT and the asynchronous one of DISCARD refuse it, the
     * state refuses PUBLISH with a reason of its own, and ARCHIVE with that of its policy.
     */
    private static final List<DocTransition> ASKED = List.of(SUBMIT, DISCARD, PUBLISH, ARCHIVE);

    private static final List<Optional<Refused>> REASONS = List.of(Optional.of(Refused.UNTITLED),
            Optional.of(Refused.LEASED), Optional.of(Refused.UNREVIEWED), Optional.of(Refused.STILL_A_DRAFT));

    private static final List<Optional<Counted>> DETAILS = List.of(Optional.of(new Counted(Refused.UNTITLED, 1)),
            Optional.of(new Counted(Refused.LEASED, 2)), Optional.empty(), Optional.empty());

    private final StateMachine<Doc, DocStatus, DocTransition> machine = StateMachines.from(graph())
            .state(Doc::status, Doc::setStatus).identity(Doc::id).asyncTimeout(Duration.ofSeconds(30)).recordTrail()
            .build();

    private static GraphDefinition<Doc, DocStatus, DocTransition> graph() {
        return StateGraph.define(DOCS).initial(DRAFT).terminal(ARCHIVED)
                .statePolicy(DRAFT, Refused.STILL_A_DRAFT)
                .reject(DRAFT, PUBLISH, Refused.UNREVIEWED)
                .statePolicy(REVIEW, Refused.NOT_A_DRAFT)
                .statePolicy(PUBLISHED, Refused.NOT_A_DRAFT)
                .transition(SUBMIT, DRAFT, REVIEW)
                    .guard(READY_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                            GuardResult.reject(new Counted(Refused.UNTITLED, 1)))
                    .endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED)
                    .asyncGuard(REMOTE_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                            CompletableFuture.supplyAsync(() ->
                                    GuardResult.reject(new Counted(Refused.LEASED, 2))))
                    .endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
    }

    private Outcome.Rejected<Doc, DocStatus, DocTransition> executed(DocTransition id) {
        return machine.execute(new Doc(1, DRAFT), id).asRejected().orElseThrow();
    }

    @Test
    void anOutcomeAnswersTheConstantAndTheDetail() {
        List<Optional<Refused>> reasons = new ArrayList<>();
        List<Optional<Counted>> details = new ArrayList<>();
        for (DocTransition id : ASKED) {
            reasons.add(executed(id).reason(Refused.class));
            details.add(executed(id).detail(Counted.class));
        }
        assertEquals(REASONS, reasons);
        assertEquals(DETAILS, details);
    }

    @Test
    void aCheckAnswersTheConstantAndTheDetail() {
        List<Optional<Refused>> reasons = new ArrayList<>();
        List<Optional<Counted>> details = new ArrayList<>();
        for (DocTransition id : ASKED) {
            Eligibility.Ineligible<Doc, DocStatus, DocTransition> ineligible =
                    machine.eligibility(new Doc(1, DRAFT), id).asIneligible().orElseThrow();
            reasons.add(ineligible.reason(Refused.class));
            details.add(ineligible.detail(Counted.class));
        }
        assertEquals(REASONS, reasons);
        assertEquals(DETAILS, details);
    }

    @Test
    void theRejectionsOfAChoiceAnswerTheConstantAndTheDetail() {
        List<Optional<Refused>> reasons = new ArrayList<>();
        List<Optional<Counted>> details = new ArrayList<>();
        for (Eligibility.Ineligible<Doc, DocStatus, DocTransition> rejection :
                machine.choose(new Doc(1, DRAFT), ASKED).asIgnored().orElseThrow().rejections()) {
            reasons.add(rejection.reason(Refused.class));
            details.add(rejection.detail(Counted.class));
        }
        assertEquals(REASONS, reasons);
        assertEquals(DETAILS, details);
    }

    @Test
    void theTrailAnswersTheConstantAndTheDetail() {
        List<Optional<Refused>> reasons = new ArrayList<>();
        List<Optional<Counted>> details = new ArrayList<>();
        for (DocTransition id : ASKED) {
            FlowEntry.Rejected entry = assertInstanceOf(FlowEntry.Rejected.class,
                    executed(id).flow().trail().getLast());
            reasons.add(entry.reason(Refused.class));
            details.add(entry.detail(Counted.class));
        }
        assertEquals(REASONS, reasons);
        assertEquals(DETAILS, details);
    }

    @Test
    void theClassOfAnotherDetailAnswersNone() {
        assertEquals(Optional.empty(), executed(SUBMIT).detail(Unused.class));
    }

    /** {@code machine} refuses {@code id} as {@code kind}, in the words of the library and without a constant. */
    private static <E, S extends Enum<S>, T extends Enum<T>> void assertWordedByTheLibrary(
            StateMachine<E, S, T> machine, E entity, T id, RejectionKind kind, String text) {
        Outcome.Rejected<E, S, T> outcome = machine.execute(entity, id).asRejected().orElseThrow();
        Eligibility.Ineligible<E, S, T> check = machine.eligibility(entity, id).asIneligible().orElseThrow();
        assertEquals(List.of(kind, Optional.empty(), Optional.empty(), Optional.of(text)),
                List.of(outcome.kind(), outcome.reason(Refused.class), outcome.detail(), outcome.explanation()));
        assertEquals(List.of(kind, Optional.empty(), Optional.empty(), Optional.of(text)),
                List.of(check.kind(), check.reason(Refused.class), check.detail(), check.explanation()));
    }

    @Test
    void aTerminalStateWithoutAPolicyHasNoConstant() {
        assertWordedByTheLibrary(machine, new Doc(1, ARCHIVED), SUBMIT, RejectionKind.NO_TRANSITION,
                ARCHIVED_IS_TERMINAL);
    }

    @Test
    void aDetachedChildHasNoConstant() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.CANCELLED).attachDeposit(deposit);
        try (MachineRegistry registry = new Billing().registry()) {
            assertWordedByTheLibrary(registry.of(PAYMENTS), deposit, PaymentTransition.CAPTURE,
                    RejectionKind.DETACHED, NOT_HELD_BY_A_BOOKING);
        }
    }

    @Test
    void aReservedExitHasNoConstant() {
        Booking booking = new Booking(1, BookingStatus.DEPOSIT)
                .attachDeposit(new Payment(1, PaymentStatus.AUTHORIZING));
        try (MachineRegistry registry = new Billing().registry()) {
            assertWordedByTheLibrary(registry.of(BOOKINGS), booking, BookingTransition.DEPOSIT_PAID,
                    RejectionKind.RESERVED_EXIT, DEPOSIT_PAID_RESERVED);
        }
    }
}
