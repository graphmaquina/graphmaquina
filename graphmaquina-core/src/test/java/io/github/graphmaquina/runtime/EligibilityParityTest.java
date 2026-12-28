package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.api.RejectionKind.NO_TRANSITION;
import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocGraphs.plain;
import static io.github.graphmaquina.fixtures.DocParts.A_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.B_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.C_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.D_GUARD;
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
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionGuard;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocMachines;
import io.github.graphmaquina.fixtures.DocReasons;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.GuardProbe;
import io.github.graphmaquina.fixtures.Refusal;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.StateName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * An eligibility check refuses exactly as execute would, on two equal entities, one asked and one executed. Where
 * execute returns a {@code Rejected}, the check is {@code Ineligible} with the same kind, reason and guard; where it
 * does not, the check is {@code Eligible}. The cases cover an identifier with no edge, a reason of the policy declared
 * for that identifier and its default, a terminal state with no policy, a synchronous guard rejecting first and last,
 * an asynchronous one, an input present and absent, and a machine of a registry and a standalone one. The guards run
 * in the same order and stop at the same one in both.
 */
class EligibilityParityTest {

    /** What the guards a, b and c, the asynchronous one and the one that needs a note reject with. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        NO_A("no a"),
        NO_B("no b"),
        NO_C("no c"),
        REMOTE_SAID_NO("remote said no"),
        NOTE_REQUIRED("a note is required");

        private final String text;
    }

    private static final Duration ASYNC_TIMEOUT = Duration.ofSeconds(10);

    private static final GuardName NEEDS_NOTE = new GuardName("needsNote");

    /**
     * One question to {@code machine}: the identifier {@code id} for a doc in {@code state}, with {@code input} when
     * there is one, and the refusal both ways are expected to give, empty when they admit it.
     */
    private record Case(String name, StateMachine<Doc, DocStatus, DocTransition> machine, DocStatus state,
                        DocTransition id, Optional<Object> input, Optional<Refusal> expected) {

        Eligibility<Doc, DocStatus, DocTransition> ask(Doc doc) {
            return input.map((Object each) -> machine.eligibility(doc, id, each))
                    .orElseGet(() -> machine.eligibility(doc, id));
        }

        Outcome<Doc, DocStatus, DocTransition> run(Doc doc) {
            return input.map((Object each) -> machine.execute(doc, id, each))
                    .orElseGet(() -> machine.execute(doc, id));
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static Case question(String name, StateMachine<Doc, DocStatus, DocTransition> machine, DocStatus state,
                            DocTransition id, Optional<Refusal> expected) {
        return new Case(name, machine, state, id, Optional.empty(), expected);
    }

    private static Case questionWith(String name, StateMachine<Doc, DocStatus, DocTransition> machine, Object input,
                                Optional<Refusal> expected) {
        return new Case(name, machine, DRAFT, SUBMIT, Optional.of(input), expected);
    }

    private static StateMachine<Doc, DocStatus, DocTransition> registered(
            GraphDefinition<Doc, DocStatus, DocTransition> graph) {
        return DocMachines.registry(graph, ASYNC_TIMEOUT).of(DOCS);
    }

    private static StateMachine<Doc, DocStatus, DocTransition> standalone(
            GraphDefinition<Doc, DocStatus, DocTransition> graph) {
        return StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id).build();
    }

    /** A review that refuses SUBMIT for a reason of its own and every other identifier for the default one. */
    private static GraphDefinition<Doc, DocStatus, DocTransition> reasoned() {
        return docStates()
                .reject(REVIEW, SUBMIT, DocReasons.ALREADY_IN_REVIEW)
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
    }

    /** A guard of its own that passes: one edge refuses to declare the same guard twice. */
    private static TransitionGuard<Doc, DocStatus, DocTransition> passing() {
        return new GuardProbe<>();
    }

    /** A guard of its own that rejects with {@code reason}. */
    private static TransitionGuard<Doc, DocStatus, DocTransition> rejecting(Reason reason) {
        GuardProbe<Doc, DocStatus, DocTransition> probe = new GuardProbe<>();
        probe.verdict = (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.reject(reason);
        return probe;
    }

    /** SUBMIT with the guards a, b and c, whose verdicts are {@code first}, {@code second} and {@code third}. */
    private static UnaryOperator<TransitionBuilder<Doc, DocStatus, DocTransition>> three(
            TransitionGuard<Doc, DocStatus, DocTransition> first,
            TransitionGuard<Doc, DocStatus, DocTransition> second,
            TransitionGuard<Doc, DocStatus, DocTransition> third) {
        return (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(A_GUARD, first).guard(B_GUARD, second).guard(C_GUARD, third);
    }

    /** SUBMIT with a guard that passes and an asynchronous one, remote, that rejects. */
    private static UnaryOperator<TransitionBuilder<Doc, DocStatus, DocTransition>> remoteRejects() {
        return (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(new GuardName("local"), passing())
                .asyncGuard(REMOTE_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                        CompletableFuture.completedFuture(GuardResult.reject(Reason.REMOTE_SAID_NO)));
    }

    /** SUBMIT with a guard that rejects unless the input is a String. */
    private static UnaryOperator<TransitionBuilder<Doc, DocStatus, DocTransition>> needsNote() {
        return (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(NEEDS_NOTE, (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                        ctx.input(String.class).map((String note) -> GuardResult.pass())
                                .orElseGet(() -> GuardResult.reject(Reason.NOTE_REQUIRED)));
    }

    static Stream<Case> edgeCases() {
        StateMachine<Doc, DocStatus, DocTransition> reasoned = registered(reasoned());
        StateMachine<Doc, DocStatus, DocTransition> bare = registered(plain());
        return Stream.of(
                question("no edge", bare, DRAFT, PUBLISH,
                        Refusal.of(DRAFT, PUBLISH, NO_TRANSITION, DocReasons.DRAFT_SUBMITTED_OR_DISCARDED)),
                question("reason of the identifier", reasoned, REVIEW, SUBMIT,
                        Refusal.of(REVIEW, SUBMIT, NO_TRANSITION, DocReasons.ALREADY_IN_REVIEW)),
                question("otherwise", reasoned, REVIEW, DISCARD,
                        Refusal.of(REVIEW, DISCARD, NO_TRANSITION, DocReasons.REVIEW_PUBLISHED)),
                question("terminal state with no policy", bare, ARCHIVED, SUBMIT,
                        Refusal.of(ARCHIVED, SUBMIT, NO_TRANSITION, EngineReason.terminal(StateName.of(ARCHIVED)))),
                question("edge of a registry machine", bare, DRAFT, SUBMIT, Optional.empty()));
    }

    static Stream<Case> guardCases() {
        StateMachine<Doc, DocStatus, DocTransition> first = registered(docs(
                three(rejecting(Reason.NO_A), passing(), rejecting(Reason.NO_C))));
        StateMachine<Doc, DocStatus, DocTransition> last = registered(docs(
                three(passing(), passing(), rejecting(Reason.NO_C))));
        StateMachine<Doc, DocStatus, DocTransition> allPass = registered(docs(
                three(passing(), passing(), passing())));
        StateMachine<Doc, DocStatus, DocTransition> note = registered(docs(needsNote()));
        return Stream.of(
                question("first synchronous guard rejects", first, DRAFT, SUBMIT,
                        Refusal.byGuard(DRAFT, SUBMIT, A_GUARD, Reason.NO_A)),
                question("last synchronous guard rejects", last, DRAFT, SUBMIT,
                        Refusal.byGuard(DRAFT, SUBMIT, C_GUARD, Reason.NO_C)),
                question("every guard passes", allPass, DRAFT, SUBMIT, Optional.empty()),
                question("asynchronous guard rejects", registered(docs(remoteRejects())), DRAFT, SUBMIT,
                        Refusal.byGuard(DRAFT, SUBMIT, REMOTE_GUARD, Reason.REMOTE_SAID_NO)),
                questionWith("input present", note, "urgent", Optional.empty()),
                question("input absent", note, DRAFT, SUBMIT,
                        Refusal.byGuard(DRAFT, SUBMIT, NEEDS_NOTE, Reason.NOTE_REQUIRED)));
    }

    static Stream<Case> standaloneCases() {
        StateMachine<Doc, DocStatus, DocTransition> bare = standalone(plain());
        StateMachine<Doc, DocStatus, DocTransition> rejecting = standalone(docs(
                three(passing(), rejecting(Reason.NO_B), passing())));
        return Stream.of(
                question("standalone edge", bare, DRAFT, SUBMIT, Optional.empty()),
                question("standalone terminal state with no policy", bare, ARCHIVED, SUBMIT,
                        Refusal.of(ARCHIVED, SUBMIT, NO_TRANSITION, EngineReason.terminal(StateName.of(ARCHIVED)))),
                question("standalone guard rejects", rejecting, DRAFT, SUBMIT,
                        Refusal.byGuard(DRAFT, SUBMIT, B_GUARD, Reason.NO_B)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource({"edgeCases", "guardCases", "standaloneCases"})
    void checkIsIneligibleExactlyWhereExecuteRejects(Case each) {
        Eligibility<Doc, DocStatus, DocTransition> answer = each.ask(new Doc(1, each.state()));
        Outcome<Doc, DocStatus, DocTransition> outcome = each.run(new Doc(1, each.state()));
        assertEquals(each.expected(), Refusal.ofCheck(answer));
        assertEquals(each.expected(), Refusal.ofExecute(outcome));
        assertEquals(each.state() == ARCHIVED ? Optional.of(ARCHIVED_IS_TERMINAL)
                : each.expected().map((Refusal refusal) -> refusal.reason().text()), answer.explanation());
        assertEquals(outcome.asRejected().isEmpty(), answer.isEligible());
        assertEquals(outcome.asApplied().isPresent(), answer.isEligible());
        assertEquals(List.of(each.state(), each.id()), List.of(answer.from(), answer.transition()));
    }

    /** Each noting guard, which is also the reason it rejects with, in the words of its name. */
    @RequiredArgsConstructor
    private enum Noted implements RejectionReason {
        A(A_GUARD),
        B(B_GUARD),
        C(C_GUARD),
        D(D_GUARD);

        private final GuardName guard;

        @Override
        public String text() {
            return guard.value();
        }
    }

    /** The guard of {@code noted}, which notes its name in {@code seen} and rejects when {@code rejecting} is it. */
    private static GuardProbe<Doc, DocStatus, DocTransition> noting(Noted noted, List<GuardName> seen,
                                                                    Optional<GuardName> rejecting) {
        GuardProbe<Doc, DocStatus, DocTransition> probe = new GuardProbe<>();
        probe.verdict = (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
            seen.add(noted.guard);
            return rejecting.filter(noted.guard::equals).map((GuardName name) -> GuardResult.reject(noted))
                    .orElseGet(GuardResult::pass);
        };
        return probe;
    }

    /** SUBMIT with the guards a, b (asynchronous), c and d, which note their names in {@code seen}. */
    private static StateMachine<Doc, DocStatus, DocTransition> noters(List<GuardName> seen,
                                                                       Optional<GuardName> rejecting) {
        GuardProbe<Doc, DocStatus, DocTransition> b = noting(Noted.B, seen, rejecting);
        return registered(docs((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(A_GUARD, noting(Noted.A, seen, rejecting))
                .asyncGuard(B_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                        CompletableFuture.completedFuture(b.test(ctx)))
                .guard(C_GUARD, noting(Noted.C, seen, rejecting))
                .guard(D_GUARD, noting(Noted.D, seen, rejecting))));
    }

    static Stream<Arguments> rejectingGuards() {
        return Stream.of(
                Arguments.of(Optional.empty(), List.of(A_GUARD, B_GUARD, C_GUARD, D_GUARD)),
                Arguments.of(Optional.of(A_GUARD), List.of(A_GUARD)),
                Arguments.of(Optional.of(B_GUARD), List.of(A_GUARD, B_GUARD)),
                Arguments.of(Optional.of(C_GUARD), List.of(A_GUARD, B_GUARD, C_GUARD)),
                Arguments.of(Optional.of(D_GUARD), List.of(A_GUARD, B_GUARD, C_GUARD, D_GUARD)));
    }

    /** The guards run in declaration order and the first that rejects stops the rest, in the check and in execute. */
    @ParameterizedTest
    @MethodSource("rejectingGuards")
    void guardOrderMatchesExecute(Optional<GuardName> rejecting, List<GuardName> expected) {
        List<GuardName> seen = new ArrayList<>();
        StateMachine<Doc, DocStatus, DocTransition> machine = noters(seen, rejecting);
        machine.eligibility(new Doc(1, DRAFT), SUBMIT);
        List<GuardName> checked = List.copyOf(seen);
        seen.clear();
        machine.execute(new Doc(2, DRAFT), SUBMIT);
        assertEquals(expected, checked);
        assertEquals(expected, seen);
    }
}
