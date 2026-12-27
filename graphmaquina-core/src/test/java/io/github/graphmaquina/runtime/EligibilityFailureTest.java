package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocParts.ALWAYS;
import static io.github.graphmaquina.fixtures.DocParts.ASKS_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.ASKS_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.COUNTS_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.REMOTE_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.SILENT_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.WAITS_GUARD;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedTexts.BOOM;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_DOC_IDENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_ENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_INPUT;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_TRANSITION;
import static io.github.graphmaquina.fixtures.SharedTexts.VALUE;
import static io.github.graphmaquina.runtime.GivenReasons.DOWN;
import static io.github.graphmaquina.runtime.GivenReasons.INVARIANT_BROKEN;
import static io.github.graphmaquina.runtime.GivenReasons.NO_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.EligibilityCheckException;
import io.github.graphmaquina.error.ReentrantTransitionException;
import io.github.graphmaquina.error.UninitializedStateException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocGraphs;
import io.github.graphmaquina.fixtures.DocMachines;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.GuardProbe;
import io.github.graphmaquina.fixtures.OrderTransition;
import io.github.graphmaquina.name.GuardName;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * An eligibility check that cannot reach an answer throws an {@link EligibilityCheckException}, and no
 * {@link CallFailedException} hides in its causes: with the guard that threw, its stage's failure unwrapped from
 * CompletionException or ExecutionException, a null verdict, a wait past the deadline or ended by an interrupt, a null
 * state, a state of another type, which the engine could not go on with, or an identity that cannot be read, it names
 * the entity, the state it read and the guard in flight when it knew them, and its cause. An Error propagates as
 * itself. A check is refused before it starts where no call may start, from an action, an observer or a watch's owner
 * lookup, while a guard may check another entity. While a check runs, its guards can start neither a call nor a
 * reevaluation, though they may check another entity, and its state getter can start none of the three.
 */
class EligibilityFailureTest {

    private static final GuardName BOOM_GUARD = new GuardName("boom");
    private static final GuardName STUCK_GUARD = new GuardName("stuck");
    private static final GuardName MOVES_GUARD = new GuardName("moves");

    /** The doc machine of a registry of its own, whose SUBMIT edge {@code submit} shapes. */
    private static StateMachine<Doc, DocStatus, DocTransition> machine(
            UnaryOperator<TransitionBuilder<Doc, DocStatus, DocTransition>> submit) {
        return DocMachines.registry(docs(submit)).of(DOCS);
    }

    /** {@link #machine} with the asyncTimeout {@code timeout}, which an asynchronous guard needs. */
    private static StateMachine<Doc, DocStatus, DocTransition> timed(
            UnaryOperator<TransitionBuilder<Doc, DocStatus, DocTransition>> submit, Duration timeout) {
        return DocMachines.registry(docs(submit), timeout).of(DOCS);
    }

    /** What checking SUBMIT for a doc in DRAFT on {@code machine} throws. */
    private static EligibilityCheckException failure(StateMachine<Doc, DocStatus, DocTransition> machine) {
        return assertThrows(EligibilityCheckException.class, () -> machine.eligibility(new Doc(1, DRAFT), SUBMIT));
    }

    /** A machine whose guard {@code boom} throws {@code thrown}. */
    private static StateMachine<Doc, DocStatus, DocTransition> throwing(RuntimeException thrown) {
        return machine((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(BOOM_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                    throw thrown;
                }));
    }

    /** A machine whose asynchronous guard {@code remote} completes its stage with {@code CompletionException(cause)}. */
    private static StateMachine<Doc, DocStatus, DocTransition> asyncFailing(Throwable cause) {
        return asyncCompletingWith(new CompletionException(cause));
    }

    /** A machine whose asynchronous guard {@code remote} completes its stage exceptionally with {@code failure}. */
    private static StateMachine<Doc, DocStatus, DocTransition> asyncCompletingWith(Throwable failure) {
        return timed((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .asyncGuard(REMOTE_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                        CompletableFuture.<GuardResult>failedFuture(failure)),
                Duration.ofSeconds(10));
    }

    /** A machine whose guard {@code silent} answers null. */
    private static StateMachine<Doc, DocStatus, DocTransition> nullVerdict() {
        return machine((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(SILENT_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> null));
    }

    /** A machine whose asynchronous guard {@code stuck} never completes, under a deadline of 50 ms. */
    private static StateMachine<Doc, DocStatus, DocTransition> neverCompletes() {
        return timed((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .asyncGuard(STUCK_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                        new CompletableFuture<GuardResult>()),
                Duration.ofMillis(50));
    }

    /** A machine whose state getter answers null. */
    private static StateMachine<Doc, DocStatus, DocTransition> nullState() {
        return MachineRegistry.builder()
                .add(StateMachines.from(DocGraphs.plain()).state((Doc doc) -> (DocStatus) null, Doc::setStatus)
                        .identity(Doc::id))
                .build()
                .of(DOCS);
    }

    @Test
    void guardThatThrowsFailsTheCheck() {
        IllegalStateException boom = new IllegalStateException(BOOM);
        Doc doc = new Doc(1, DRAFT);
        EligibilityCheckException error = assertThrows(EligibilityCheckException.class,
                () -> throwing(boom).eligibility(doc, SUBMIT));
        assertSame(boom, error.getCause());
        assertEquals(Optional.of(BOOM_GUARD), error.guard());
        assertEquals(Optional.of(DRAFT), error.from());
        assertEquals(List.of(DOCS, doc, SUBMIT), List.of(error.key(), error.entity(), error.transition()));
        assertEquals("eligibility of SUBMIT for Doc/DocStatus#1 DRAFT could not be decided: the guard boom threw"
                + " java.lang.IllegalStateException: boom", error.getMessage());
    }

    static Stream<Arguments> wrappedFailures() {
        IOException down = new IOException(DOWN);
        return Stream.of(new CompletionException(down), new ExecutionException(down)).map((Exception wrapper) ->
                Arguments.of(Named.of(wrapper.getClass().getSimpleName(), wrapper), down));
    }

    /** What the stage completed with is unwrapped from CompletionException and ExecutionException alike. */
    @ParameterizedTest
    @MethodSource("wrappedFailures")
    void asyncGuardFailureIsUnwrapped(Throwable completion, IOException down) {
        EligibilityCheckException error = failure(asyncCompletingWith(completion));
        assertSame(down, error.getCause());
        assertEquals(Optional.of(REMOTE_GUARD), error.guard());
        assertEquals(Optional.of(DRAFT), error.from());
    }

    @Test
    void nullVerdictFailsTheCheck() {
        EligibilityCheckException error = failure(nullVerdict());
        assertNull(error.getCause());
        assertEquals(Optional.of(SILENT_GUARD), error.guard());
        assertEquals("eligibility of SUBMIT for Doc/DocStatus#1 DRAFT could not be decided: the guard silent"
                + " returned null", error.getMessage());
    }

    @Test
    void asyncTimeoutFailsTheCheck() {
        EligibilityCheckException error = failure(neverCompletes());
        assertInstanceOf(TimeoutException.class, error.getCause());
        assertEquals(Optional.of(STUCK_GUARD), error.guard());
        assertEquals(Optional.of(DRAFT), error.from());
    }

    /** A machine whose asynchronous guard {@code remote} returns what {@code stage} supplies, under a deadline. */
    private static StateMachine<Doc, DocStatus, DocTransition> asyncReturning(
            Supplier<CompletionStage<GuardResult>> stage) {
        return timed((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .asyncGuard(REMOTE_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> stage.get()),
                Duration.ofSeconds(10));
    }

    static Stream<Arguments> asyncNulls() {
        Supplier<CompletionStage<GuardResult>> noStage = () -> null;
        Supplier<CompletionStage<GuardResult>> nullAnswer = () -> CompletableFuture.completedFuture(null);
        return Stream.of(
                Arguments.of(Named.of("a null stage", asyncReturning(noStage)),
                        "the guard remote returned a null stage"),
                Arguments.of(Named.of("a stage that answers null", asyncReturning(nullAnswer)),
                        "the guard remote returned null"));
    }

    /** The engine finds the null, so the failure has no cause. */
    @ParameterizedTest
    @MethodSource("asyncNulls")
    void asyncGuardThatReturnsNullFailsTheCheck(StateMachine<Doc, DocStatus, DocTransition> machine, String reason) {
        EligibilityCheckException error = failure(machine);
        assertNull(error.getCause());
        assertEquals(Optional.of(REMOTE_GUARD), error.guard());
        assertEquals("eligibility of SUBMIT for Doc/DocStatus#1 DRAFT could not be decided: " + reason,
                error.getMessage());
    }

    @Test
    void nullStateFailsTheCheck() {
        EligibilityCheckException error = failure(nullState());
        assertInstanceOf(UninitializedStateException.class, error.getCause());
        assertEquals(Optional.empty(), error.from());
        assertEquals(Optional.empty(), error.guard());
        assertTrue(error.getMessage().startsWith("eligibility of SUBMIT for Doc/DocStatus#1 ? could not be decided:"
                + " reading the entity threw "), error.getMessage());
    }

    /** The identity was not read, so the message names the machine's key alone. */
    @Test
    void identityThatThrowsFailsTheCheck() {
        IllegalStateException unreadable = new IllegalStateException(NO_ID);
        EligibilityCheckException error = failure(unidentifiable(unreadable));
        assertSame(unreadable, error.getCause());
        assertEquals(Optional.empty(), error.from());
        assertEquals(Optional.empty(), error.guard());
        assertEquals("eligibility of SUBMIT for Doc/DocStatus ? could not be decided: reading the entity threw"
                + " java.lang.IllegalStateException: no id", error.getMessage());
    }

    /** The engine finds the null: its NullPointerException is the cause, and the message names the key alone. */
    @Test
    void nullIdentityFailsTheCheck() {
        EligibilityCheckException error = failure(nullIdentity());
        NullPointerException cause = assertInstanceOf(NullPointerException.class, error.getCause());
        assertEquals(NULL_DOC_IDENTITY, cause.getMessage());
        assertEquals(Optional.empty(), error.from());
        assertEquals(Optional.empty(), error.guard());
        assertEquals("eligibility of SUBMIT for Doc/DocStatus ? could not be decided: reading the entity threw"
                + " java.lang.NullPointerException: identity of Doc/DocStatus returned null", error.getMessage());
    }

    /**
     * A state getter that broke its type through an unchecked cast: the edge lookup refuses the state it read with an
     * IllegalArgumentException, which is no abort of the check, so the check names that state and the engine could
     * not go on.
     */
    @Test
    void stateOfAnotherTypeFailsTheCheckAsTheEngineCouldNotGoOn() {
        @SuppressWarnings({"unchecked", "rawtypes"})
        Function<Doc, DocStatus> broken = (Function) (Function<Doc, Object>) (Doc read) -> DayOfWeek.MONDAY;
        EligibilityCheckException error = failure(MachineRegistry.builder()
                .add(StateMachines.from(DocGraphs.plain()).state(broken, Doc::setStatus).identity(Doc::id))
                .build()
                .of(DOCS));
        assertInstanceOf(IllegalArgumentException.class, error.getCause());
        assertEquals(Optional.of(DayOfWeek.MONDAY), error.from());
        assertEquals(Optional.empty(), error.guard());
        assertEquals("eligibility of SUBMIT for Doc/DocStatus#1 MONDAY could not be decided: the engine could not go"
                + " on: java.lang.IllegalArgumentException: state must belong to io.github.graphmaquina.fixtures"
                + ".DocStatus: MONDAY", error.getMessage());
    }

    /** A machine whose identity function throws {@code thrown}. */
    private static StateMachine<Doc, DocStatus, DocTransition> unidentifiable(RuntimeException thrown) {
        return MachineRegistry.builder()
                .add(StateMachines.from(DocGraphs.plain()).state(Doc::status, Doc::setStatus)
                        .identity((Doc doc) -> {
                            throw thrown;
                        }))
                .build()
                .of(DOCS);
    }

    /** A machine whose identity function answers null. */
    private static StateMachine<Doc, DocStatus, DocTransition> nullIdentity() {
        return MachineRegistry.builder()
                .add(StateMachines.from(DocGraphs.plain()).state(Doc::status, Doc::setStatus)
                        .identity((Doc doc) -> null))
                .build()
                .of(DOCS);
    }

    /**
     * A machine whose asynchronous guard {@code waits} interrupts its own thread, then returns a stage that never
     * completes: the wait for it ends on the interrupt.
     */
    private static StateMachine<Doc, DocStatus, DocTransition> interruptedWhileWaiting() {
        return timed((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .asyncGuard(WAITS_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                    Thread.currentThread().interrupt();
                    return new CompletableFuture<GuardResult>();
                }),
                Duration.ofSeconds(10));
    }

    /** An interrupted wait fails the check with the InterruptedException, and the thread stays interrupted. */
    @Test
    void interruptedWaitFailsTheCheck() {
        StateMachine<Doc, DocStatus, DocTransition> m = interruptedWhileWaiting();
        EligibilityCheckException error;
        boolean interrupted;
        try {
            error = failure(m);
        } finally {
            interrupted = Thread.interrupted();
        }
        assertTrue(interrupted);
        assertInstanceOf(InterruptedException.class, error.getCause());
        assertEquals(Optional.of(WAITS_GUARD), error.guard());
        assertEquals(Optional.of(DRAFT), error.from());
    }

    @Test
    void errorPropagatesAsItself() {
        AssertionError fatal = new AssertionError(INVARIANT_BROKEN);
        assertSame(fatal, assertThrows(AssertionError.class,
                () -> throwingError(fatal).eligibility(new Doc(1, DRAFT), SUBMIT)));
    }

    static Stream<Arguments> failingChecks() {
        return Stream.of(
                Arguments.of(CheckFault.THROWING_GUARD.in(throwing(new IllegalStateException(BOOM))),
                        EligibilityCheckException.class),
                Arguments.of(Named.of("a stage that fails", asyncFailing(new IOException(DOWN))),
                        EligibilityCheckException.class),
                Arguments.of(CheckFault.NULL_VERDICT.in(nullVerdict()), EligibilityCheckException.class),
                Arguments.of(Named.of("a wait past the deadline", neverCompletes()), EligibilityCheckException.class),
                Arguments.of(CheckFault.NULL_STATE.in(nullState()), EligibilityCheckException.class),
                Arguments.of(Named.of("an identity that throws", unidentifiable(new IllegalStateException(NO_ID))),
                        EligibilityCheckException.class),
                Arguments.of(Named.of("an identity that answers null", nullIdentity()),
                        EligibilityCheckException.class),
                Arguments.of(Named.of("an Error", throwingError(new AssertionError(INVARIANT_BROKEN))),
                        AssertionError.class));
    }

    /** A machine whose guard throws {@code fatal}. */
    private static StateMachine<Doc, DocStatus, DocTransition> throwingError(AssertionError fatal) {
        return machine((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(new GuardName("fatal"), (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                    throw fatal;
                }));
    }

    @ParameterizedTest
    @MethodSource("failingChecks")
    void checkIsNeverACallFailure(StateMachine<Doc, DocStatus, DocTransition> machine,
                                  Class<? extends Throwable> expected) {
        Throwable thrown = assertThrows(Throwable.class, () -> machine.eligibility(new Doc(1, DRAFT), SUBMIT));
        assertInstanceOf(expected, thrown);
        assertEquals(List.of(), chainOf(thrown).stream()
                .filter((Throwable each) -> each instanceof CallFailedException).toList());
    }

    /** {@code thrown}, its causes and everything any of them suppresses, each once. */
    private static List<Throwable> chainOf(Throwable thrown) {
        List<Throwable> chain = new ArrayList<>();
        collect(thrown, chain);
        return chain;
    }

    /** Adds {@code thrown} to {@code chain}, then what it suppresses and its cause, unless the chain holds it. */
    private static void collect(Throwable thrown, List<Throwable> chain) {
        if (chain.contains(thrown)) {
            return;
        }
        chain.add(thrown);
        for (Throwable suppressed : thrown.getSuppressed()) {
            collect(suppressed, chain);
        }
        Optional.ofNullable(thrown.getCause()).ifPresent((Throwable cause) -> collect(cause, chain));
    }

    /** A synchronous guard may check an entity that the call does not hold: the check runs, nested in the call. */
    @Test
    void aCheckFromAGuardOnAnotherEntityRuns() {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> self = new AtomicReference<>();
        List<Eligibility<Doc, DocStatus, DocTransition>> answers = new ArrayList<>();
        Doc other = new Doc(2, DRAFT);
        self.set(machine((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(ASKS_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                    answers.add(self.get().eligibility(other, DISCARD));
                    return GuardResult.pass();
                })));
        assertInstanceOf(Outcome.Applied.class, self.get().execute(new Doc(1, DRAFT), SUBMIT));
        assertEquals(List.of(new Eligibility.Eligible<>(other, DRAFT, DISCARD)), answers);
        assertEquals(DRAFT, other.status());
    }

    @Test
    void checkFromAnActionIsReentrant() {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> self = new AtomicReference<>();
        List<ReentrantTransitionException> caught = new ArrayList<>();
        Doc other = new Doc(2, DRAFT);
        self.set(machine((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .action(ASKS_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                    caught.add(assertThrows(ReentrantTransitionException.class,
                            () -> self.get().eligibility(other, DISCARD, VALUE)));
                    return ActionOutcome.ok();
                })));
        assertInstanceOf(Outcome.Applied.class, self.get().execute(new Doc(1, DRAFT), SUBMIT));
        assertEquals(1, caught.size());
        assertSame(other, caught.get(0).entity());
    }

    @Test
    void checkFromAnObserverIsReentrant() {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> self = new AtomicReference<>();
        List<ReentrantTransitionException> caught = new ArrayList<>();
        Doc other = new Doc(2, DRAFT);
        MachineObserver asking = new MachineObserver() {
            @Override
            public void onStarted(MachineCall call) {
                caught.add(assertThrows(ReentrantTransitionException.class,
                        () -> self.get().eligibility(other, DISCARD)));
            }
        };
        self.set(MachineRegistry.builder()
                .add(StateMachines.from(DocGraphs.plain()).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .observer(asking)
                .build()
                .of(DOCS));
        assertInstanceOf(Outcome.Applied.class, self.get().execute(new Doc(1, DRAFT), SUBMIT));
        assertEquals(1, caught.size());
        assertSame(other, caught.get(0).entity());
    }

    /** Each writing call that code of a check may try to start on its thread: an execute and a reevaluation. */
    static Stream<Named<BiFunction<StateMachine<Doc, DocStatus, DocTransition>, Doc, Object>>> nestedWrites() {
        BiFunction<StateMachine<Doc, DocStatus, DocTransition>, Doc, Object> execute =
                (StateMachine<Doc, DocStatus, DocTransition> m, Doc other) -> m.execute(other, DISCARD);
        BiFunction<StateMachine<Doc, DocStatus, DocTransition>, Doc, Object> reevaluate =
                (StateMachine<Doc, DocStatus, DocTransition> m, Doc other) -> m.reevaluate(other);
        return Stream.of(Operation.EXECUTE.by(execute), Operation.REEVALUATE.by(reevaluate));
    }

    /** Each call that code of a check may try to start on its thread: an execute, a reevaluation and a check. */
    static Stream<Named<BiFunction<StateMachine<Doc, DocStatus, DocTransition>, Doc, Object>>> nestedCalls() {
        BiFunction<StateMachine<Doc, DocStatus, DocTransition>, Doc, Object> eligibility =
                (StateMachine<Doc, DocStatus, DocTransition> m, Doc other) -> m.eligibility(other, DISCARD);
        return Stream.concat(nestedWrites(), Stream.of(Operation.ELIGIBILITY.by(eligibility)));
    }

    /** While a check runs, its guard cannot start a call; the refusal it lets through fails it. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("nestedWrites")
    void guardThatStartsACallDuringACheckIsReentrant(
            BiFunction<StateMachine<Doc, DocStatus, DocTransition>, Doc, Object> nested) {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> self = new AtomicReference<>();
        AtomicReference<ReentrantTransitionException> caught = new AtomicReference<>();
        Doc other = new Doc(2, DRAFT);
        self.set(machine((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(MOVES_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                    caught.set(assertThrows(ReentrantTransitionException.class,
                            () -> nested.apply(self.get(), other)));
                    throw caught.get();
                })));
        EligibilityCheckException error = failure(self.get());
        assertSame(caught.get(), error.getCause());
        assertSame(other, caught.get().entity());
        assertEquals(Optional.of(MOVES_GUARD), error.guard());
        assertEquals(DRAFT, other.status());
    }

    /** While a check runs, its guard may check another entity, nested in the check, and the check goes on. */
    @Test
    void guardThatChecksAnotherEntityDuringACheckRuns() {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> self = new AtomicReference<>();
        List<Eligibility<Doc, DocStatus, DocTransition>> answers = new ArrayList<>();
        Doc doc = new Doc(1, DRAFT);
        Doc other = new Doc(2, DRAFT);
        self.set(machine((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                .guard(ASKS_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                    answers.add(self.get().eligibility(other, DISCARD));
                    return GuardResult.pass();
                })));
        assertEquals(new Eligibility.Eligible<>(doc, DRAFT, SUBMIT), self.get().eligibility(doc, SUBMIT));
        assertEquals(List.of(new Eligibility.Eligible<>(other, DRAFT, DISCARD)), answers);
    }

    /** A state getter that starts a call or a check while a check reads it is refused, and the check fails with it. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("nestedCalls")
    void stateGetterThatStartsACallOrACheckDuringACheckIsReentrant(
            BiFunction<StateMachine<Doc, DocStatus, DocTransition>, Doc, Object> nested) {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> self = new AtomicReference<>();
        AtomicReference<ReentrantTransitionException> caught = new AtomicReference<>();
        Doc other = new Doc(2, DRAFT);
        self.set(MachineRegistry.builder()
                .add(StateMachines.from(DocGraphs.plain()).state((Doc doc) -> {
                    caught.set(assertThrows(ReentrantTransitionException.class,
                            () -> nested.apply(self.get(), other)));
                    throw caught.get();
                }, Doc::setStatus).identity(Doc::id))
                .build()
                .of(DOCS));
        EligibilityCheckException error = failure(self.get());
        assertSame(caught.get(), error.getCause());
        assertSame(other, caught.get().entity());
        assertEquals(Optional.empty(), error.from());
        assertEquals(DRAFT, other.status());
    }

    /** A watch's owner lookup runs while the thread evaluates the watch, where no check may start either. */
    @Test
    void checkFromAWatchOwnerLookupIsReentrant() {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> self = new AtomicReference<>();
        List<ReentrantTransitionException> caught = new ArrayList<>();
        Doc other = new Doc(2, DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(REVIEW, DOCS, (Doc doc) -> List.of(doc), (Doc moved) -> {
                    caught.add(assertThrows(ReentrantTransitionException.class,
                            () -> self.get().eligibility(other, DISCARD)));
                    return Optional.<Doc>empty();
                })
                    .when(ALWAYS, (Doc doc, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true).execute(PUBLISH)
                    .endWatch()
                .build();
        self.set(DocMachines.registry(graph).of(DOCS));
        assertInstanceOf(Outcome.Applied.class, self.get().execute(new Doc(1, DRAFT), SUBMIT));
        assertEquals(1, caught.size());
        assertSame(other, caught.get(0).entity());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void refusalsBeforeStart() {
        GuardProbe<Doc, DocStatus, DocTransition> guard = new GuardProbe<>();
        StateMachine<Doc, DocStatus, DocTransition> m = machine(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.guard(COUNTS_GUARD,
                        guard));
        Doc doc = new Doc(1, DRAFT);
        assertEquals(NULL_ENTITY,
                assertThrows(NullPointerException.class, () -> m.eligibility(null, SUBMIT)).getMessage());
        assertEquals(NULL_TRANSITION,
                assertThrows(NullPointerException.class, () -> m.eligibility(doc, null, VALUE)).getMessage());
        assertEquals(NULL_INPUT,
                assertThrows(NullPointerException.class, () -> m.eligibility(doc, SUBMIT, null)).getMessage());
        StateMachine raw = m;
        assertEquals("transition must belong to io.github.graphmaquina.fixtures.DocTransition: CHARGE",
                assertThrows(IllegalArgumentException.class,
                        () -> raw.eligibility(doc, OrderTransition.CHARGE)).getMessage());
        assertEquals(0, guard.calls);
    }
}
