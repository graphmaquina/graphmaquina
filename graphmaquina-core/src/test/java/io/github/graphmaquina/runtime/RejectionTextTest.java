package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.Billing.PAYMENTS;
import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocMachines.registry;
import static io.github.graphmaquina.fixtures.DocParts.CASCADES_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.READY_GUARD;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.LogLines.lines;
import static io.github.graphmaquina.fixtures.SharedTexts.BOOM;
import static io.github.graphmaquina.fixtures.SharedTexts.NOT_HELD_BY_A_BOOKING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.FlowEntry;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionDetail;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionGuard;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.export.GraphView;
import io.github.graphmaquina.export.GraphvizExporter;
import io.github.graphmaquina.export.PolicyView;
import io.github.graphmaquina.fixtures.Billing;
import io.github.graphmaquina.fixtures.Billing.Booking;
import io.github.graphmaquina.fixtures.Billing.BookingStatus;
import io.github.graphmaquina.fixtures.Billing.Payment;
import io.github.graphmaquina.fixtures.Billing.PaymentStatus;
import io.github.graphmaquina.fixtures.Billing.PaymentTransition;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.name.TransitionName;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.logging.Level;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * What the library writes about a refusal is its text: that of the guard's detail, or else that of the reason. The
 * name, the text and the {@code toString()} of a reason differ here, and the text of the detail differs from the three,
 * so a place that printed another of them would fail its test. A text that breaks once the guard has answered prints
 * as a marker and never changes how the call ends.
 */
class RejectionTextTest {

    /** Reasons whose name, text and {@code toString()} differ. */
    @Getter
    @RequiredArgsConstructor
    private enum Refused implements RejectionReason {
        UNTITLED("a draft is refused without its title"),
        UNREVIEWED("a draft is published after its review"),
        SETTLED("a review is over");

        private final String text;

        @Override
        public String toString() {
            return "constant " + ordinal();
        }
    }

    /** How many titles a draft lacks. */
    private record Missing(Refused reason, int titles) implements RejectionDetail<Refused> {
        @Override
        public String text() {
            return titles + " titles are missing";
        }
    }

    /** A detail whose text is what {@code words} answers when it is read. */
    private record Fading(Refused reason, AtomicReference<Supplier<String>> words)
            implements RejectionDetail<Refused> {
        @Override
        public String text() {
            return words.get().get();
        }
    }

    /** Refuses for three missing titles. */
    private static final TransitionGuard<Doc, DocStatus, DocTransition> UNTITLED_GUARD =
            (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.reject(new Missing(Refused.UNTITLED, 3));

    /** The doc machine, whose SUBMIT is refused by {@code guard} and whose calls record their trail. */
    private static StateMachine<Doc, DocStatus, DocTransition> submitting(
            TransitionGuard<Doc, DocStatus, DocTransition> guard) {
        return StateMachines.from(docs((TransitionBuilder<Doc, DocStatus, DocTransition> submit) ->
                submit.guard(READY_GUARD, guard))).state(Doc::status, Doc::setStatus).identity(Doc::id).recordTrail()
                .build();
    }

    private static void assertLogged(String line, LibraryLog log) {
        assertTrue(lines(log).contains(line), () -> String.join("\n", lines(log)));
    }

    @Test
    void aCallLogsTheTextOfTheRefusal() {
        try (LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            Outcome<Doc, DocStatus, DocTransition> outcome =
                    submitting(UNTITLED_GUARD).execute(new Doc(1, DRAFT), SUBMIT);
            assertEquals(Optional.of("3 titles are missing"), outcome.explanation());
            assertLogged("FINE call=A end code=GUARD_REJECTED state=DRAFT entity=Doc/DocStatus#1 records=0 starts=0"
                    + " reactions=0 aborted=0 automatic=0 reason=\"3 titles are missing\" elapsed=<us>", log);
        }
    }

    @Test
    void aCheckLogsTheTextOfTheRefusal() {
        try (LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            Eligibility<Doc, DocStatus, DocTransition> answer =
                    submitting(UNTITLED_GUARD).eligibility(new Doc(1, DRAFT), SUBMIT);
            assertEquals(Optional.of("3 titles are missing"), answer.explanation());
            assertLogged("FINE check=A end verdict=INELIGIBLE transition=SUBMIT kind=GUARD guard=Ready state=DRAFT"
                    + " entity=Doc/DocStatus#1 reason=\"3 titles are missing\" elapsed=<us>", log);
        }
    }

    @Test
    void theTrailAnswersTheTextOfTheRefusal() {
        Outcome<Doc, DocStatus, DocTransition> outcome =
                submitting(UNTITLED_GUARD).execute(new Doc(1, DRAFT), SUBMIT);
        assertEquals("3 titles are missing", ((FlowEntry.Rejected) outcome.flow().trail().getLast()).text());
    }

    @Test
    void theTraceOfAGuardPrintsTheText() {
        try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            submitting(UNTITLED_GUARD).execute(new Doc(1, DRAFT), SUBMIT);
            assertLogged("FINER call=A depth=0 guard Ready REJECT reason=\"3 titles are missing\" elapsed=<us>", log);
        }
    }

    /** The library words this refusal, which no guard gives: it has no detail, and its reason prints as its text. */
    @Test
    void theTraceOfADetachedChildPrintsTheText() {
        Payment deposit = new Payment(1, PaymentStatus.AUTHORIZING);
        new Booking(1, BookingStatus.CANCELLED).attachDeposit(deposit);
        try (MachineRegistry registry = new Billing().registry();
                LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            assertEquals(Optional.of(NOT_HELD_BY_A_BOOKING),
                    registry.of(PAYMENTS).execute(deposit, PaymentTransition.CAPTURE).explanation());
            assertLogged("FINER call=A depth=0 detached Payment/PaymentStatus#d1"
                    + " reason=\"no parent holds it in DEPOSIT or BALANCE\"", log);
        }
    }

    @Test
    void aRefusalInsideACascadeNamesTheText() {
        Doc peer = new Doc(2, DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(CASCADES_ACTION,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.cascade(DOCS, peer, DISCARD);
                            return ActionOutcome.ok();
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) ->
                        discard.guard(READY_GUARD, UNTITLED_GUARD));
        TransitionAbortedException aborted = assertThrows(TransitionAbortedException.class,
                () -> registry(graph).of(DOCS).execute(new Doc(1, DRAFT), SUBMIT));
        assertEquals("transition aborted in Doc/DocStatus DRAFT -DISCARD-> ARCHIVED: rejected inside a cascade by"
                + " guard Ready: 3 titles are missing [route Doc/DocStatus#1 → Doc/DocStatus#2]", aborted.getMessage());
    }

    @Test
    void aRefusedAutomaticCandidateIsListedByItsText() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) ->
                        submit.automatic().guard(READY_GUARD, UNTITLED_GUARD));
        try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            Outcome<Doc, DocStatus, DocTransition> outcome = registry(graph).of(DOCS).advance(new Doc(1, DRAFT));
            assertEquals(Optional.of("no candidate was admitted: SUBMIT (GUARD Ready): 3 titles are missing"),
                    outcome.explanation());
            assertLogged("FINER call=A depth=0 candidate SUBMIT refused GUARD guard=Ready: 3 titles are missing", log);
        }
    }

    /** A policy gives no detail, so its text is that of the reason. */
    @Test
    void theTooltipOfAStateDrawsTheTextOfItsPolicy() {
        GraphView view = GraphView.of(StateGraph.define(DOCS).initial(DRAFT).terminal(ARCHIVED)
                .statePolicy(DRAFT, Refused.UNTITLED).reject(DRAFT, PUBLISH, Refused.UNREVIEWED)
                .statePolicy(REVIEW, Refused.SETTLED).statePolicy(PUBLISHED, Refused.SETTLED)
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build());
        PolicyView draft = view.policies().getFirst();
        assertEquals("a draft is refused without its title", draft.otherwise());
        assertEquals(Map.of(TransitionName.of(PUBLISH), "a draft is published after its review"),
                draft.rejectionReasons());
        String dot = GraphvizExporter.render(view);
        assertTrue(dot.contains("tooltip=\"otherwise: a draft is refused without its title;"
                + " PUBLISH: a draft is published after its review\""), dot);
    }

    /** Refuses with a detail whose text turns into what {@code later} answers once the guard has built its result. */
    private static TransitionGuard<Doc, DocStatus, DocTransition> fading(Supplier<String> later) {
        return (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
            AtomicReference<Supplier<String>> words = new AtomicReference<>(() -> "the first answer");
            GuardResult result = GuardResult.reject(new Fading(Refused.UNTITLED, words));
            words.set(later);
            return result;
        };
    }

    @Test
    void aTextThatStartsToFailPrintsAPlaceholder() {
        Map<String, Supplier<String>> texts = Map.of(
                "<text returned null>", () -> null,
                "<text threw java.lang.IllegalStateException>", () -> {
                    throw new IllegalStateException(BOOM);
                },
                " ", () -> " ");
        texts.forEach((String printed, Supplier<String> later) -> {
            try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
                Outcome.Rejected<Doc, DocStatus, DocTransition> rejected = submitting(fading(later))
                        .execute(new Doc(1, DRAFT), SUBMIT).asRejected().orElseThrow();
                assertEquals(Optional.of(Refused.UNTITLED), rejected.reason(Refused.class));
                assertEquals(Optional.of(printed), rejected.explanation());
                assertLogged("FINER call=A depth=0 guard Ready REJECT reason=\"" + printed + "\" elapsed=<us>", log);
            }
        });
    }
}
