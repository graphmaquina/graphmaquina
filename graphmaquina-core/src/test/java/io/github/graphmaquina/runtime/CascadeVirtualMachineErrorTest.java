package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.runtime.DocParts.ARCHIVE_ACTION;
import static io.github.graphmaquina.runtime.DocParts.DISCARD_ACTION;
import static io.github.graphmaquina.runtime.DocParts.PUBLISH_ACTION;
import static io.github.graphmaquina.runtime.DocParts.SUBMIT_ACTION;
import static io.github.graphmaquina.runtime.DocParts.docStates;
import static io.github.graphmaquina.runtime.GivenReasons.DOWN;
import static io.github.graphmaquina.runtime.Role.FIRST;
import static io.github.graphmaquina.runtime.Role.PEER;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static io.github.graphmaquina.runtime.Role.SECOND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.AsyncTransitionAction;
import io.github.graphmaquina.api.CallFailure;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.PoisonedUnitOfWorkException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Cell;
import io.github.graphmaquina.fixtures.CellChains;
import io.github.graphmaquina.fixtures.CellStatus;
import io.github.graphmaquina.fixtures.CellTransition;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.GatewayException;
import io.github.graphmaquina.fixtures.Probe;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A VirtualMachineError that leaves a cascade, a StackOverflowError, an OutOfMemoryError or an InternalError, reaches
 * the action at once and as itself, since recording it would need the stack or the memory it ran out of. It poisons
 * the call all the same: once the action goes on, the engine records, on that step's own stack, an abort of the step
 * that carries no cause, before it reads or stores any other poison, so an action that catches the Error cannot make
 * the call commit, a later peer read or cascade of that action is refused with that abort as the original failure,
 * COLLECT does not collect it, and an earlier poison stays first. Where no callback can throw such an Error that
 * nothing records, two tests read the bytecode instead: what a cascadeAll runs once it accepted its identifier,
 * between two elements too, and the poisoning of an unknown facade. The last test runs real overflows on a thread of
 * a small stack, where even recording an ordinary failure can overflow, and checks that nothing commits.
 */
class CascadeVirtualMachineErrorTest {

    /** What an InternalError of these tests says. */
    private static final String JVM_BROKEN = "jvm";

    private static final String LOST = "the action caught an Error that ended one of its cascades: the call cannot"
            + " commit";

    final Probe<Doc, DocStatus, DocTransition> submit = new Probe<>();
    final Probe<Doc, DocStatus, DocTransition> publish = new Probe<>();
    final Probe<Doc, DocStatus, DocTransition> archive = new Probe<>();
    final Probe<Doc, DocStatus, DocTransition> discard = new Probe<>();
    final List<String> failures = new ArrayList<>();
    final AtomicReference<Throwable> observed = new AtomicReference<>();

    /**
     * SUBMIT runs {@code submit} from DRAFT; PUBLISH runs {@code publish} from REVIEW and ARCHIVE runs {@code archive}
     * from PUBLISHED, which the tests cascade into. DISCARD is SUBMIT's failure route for a GatewayException, and runs
     * {@code discard}. An observer records the phase and states written of every failure, and the failure itself.
     */
    private StateMachine<Doc, DocStatus, DocTransition> machine() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).action(SUBMIT_ACTION.value(), submit)
                    .failsOn(GatewayException.class).onFailure(DISCARD).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).action(PUBLISH_ACTION.value(), publish).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).action(ARCHIVE_ACTION.value(), archive).endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).action(DISCARD_ACTION.value(), discard).endTransition()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .observer(new MachineObserver() {
                    @Override
                    public void onFailed(MachineCall call, CallFailure failure, Duration elapsed) {
                        failures.add(failure.phase() + " " + failure.statesWritten());
                        observed.set(failure.error());
                    }
                })
                .build()
                .of(DOCS);
    }

    private static List<Error> virtualMachineErrors() {
        return List.of(new StackOverflowError(), new OutOfMemoryError("heap"), new InternalError(JVM_BROKEN));
    }

    /** {@code key FROM -ID-> TO} of the step an abort names, then its cause, then whether its message is LOST's. */
    private static String described(TransitionAbortedException abort) {
        return abort.key() + " " + abort.from().orElseThrow().name() + " -" + abort.transition().orElseThrow().name()
                + "-> " + abort.to().orElseThrow().name() + " of " + abort.entity() + ", cause " + abort.getCause()
                + (abort.getMessage().contains(LOST) ? ", lost cascade" : ", " + abort.getMessage());
    }

    /**
     * The peer's action throws the Error; the root's action catches it from its cascade and returns ok. The action
     * received the Error itself, the call aborts on the root's step, nothing is committed, and the observers hear of
     * that abort in ACTION.
     */
    @Test
    void anActionThatCatchesAVirtualMachineErrorOfItsCascadeAbortsOnItsOwnStep() {
        List<String> ends = new ArrayList<>();
        for (Error fatal : virtualMachineErrors()) {
            publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                throw fatal;
            };
            AtomicReference<Throwable> caught = new AtomicReference<>();
            submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                try {
                    ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH);
                } catch (Error swallowed) {
                    caught.set(swallowed);
                }
                return ActionOutcome.ok();
            };
            failures.clear();
            Doc doc = ROOT.doc(DRAFT);
            TransitionAbortedException abort =
                    assertThrows(TransitionAbortedException.class, () -> machine().execute(doc, SUBMIT));
            assertSame(fatal, caught.get());
            assertSame(abort, observed.get());
            ends.add(fatal.getClass().getSimpleName() + ": " + described(abort) + ", " + doc.status() + ", "
                    + failures);
        }
        assertEquals(List.of(
                "StackOverflowError: Doc/DocStatus DRAFT -SUBMIT-> REVIEW of Doc#root, cause null, lost cascade, DRAFT,"
                        + " [ACTION NONE]",
                "OutOfMemoryError: Doc/DocStatus DRAFT -SUBMIT-> REVIEW of Doc#root, cause null, lost cascade, DRAFT,"
                        + " [ACTION NONE]",
                "InternalError: Doc/DocStatus DRAFT -SUBMIT-> REVIEW of Doc#root, cause null, lost cascade, DRAFT,"
                        + " [ACTION NONE]"), ends);
    }

    /** An action that lets the Error through ends the call in that very Error, which the observers hear of. */
    @Test
    void aVirtualMachineErrorThatTheActionLetsThroughEndsTheCallAsItself() {
        StackOverflowError overflow = new StackOverflowError();
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw overflow;
        };
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH);
            return ActionOutcome.ok();
        };
        Doc doc = ROOT.doc(DRAFT);
        StackOverflowError thrown = assertThrows(StackOverflowError.class, () -> machine().execute(doc, SUBMIT));
        assertSame(overflow, thrown);
        assertSame(overflow, observed.get());
        assertEquals(List.of("ACTION NONE"), failures);
        assertEquals(DRAFT, doc.status());
    }

    /**
     * Once the action caught the Error, a peer read and a cascade of that action are refused, each with the abort of
     * its step as the original failure, and the second cascade runs nothing.
     */
    @Test
    void aPeerReadOrACascadeAfterTheCaughtErrorIsRefusedWithTheAbortOfTheStep() {
        Doc first = FIRST.doc(REVIEW);
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            if (ctx.entity() == first) {
                throw new OutOfMemoryError("heap");
            }
            return ActionOutcome.ok();
        };
        List<PoisonedUnitOfWorkException> refused = new ArrayList<>();
        Doc second = SECOND.doc(REVIEW);
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                ctx.cascade(DOCS, first, PUBLISH);
            } catch (OutOfMemoryError swallowed) {
                // The action goes on.
            }
            try {
                ctx.peer(DOCS);
            } catch (PoisonedUnitOfWorkException poisoned) {
                refused.add(poisoned);
            }
            try {
                ctx.cascade(DOCS, second, PUBLISH);
            } catch (PoisonedUnitOfWorkException poisoned) {
                refused.add(poisoned);
            }
            return ActionOutcome.ok();
        };
        TransitionAbortedException abort =
                assertThrows(TransitionAbortedException.class, () -> machine().execute(ROOT.doc(DRAFT), SUBMIT));
        assertEquals("Doc/DocStatus DRAFT -SUBMIT-> REVIEW of Doc#root, cause null, lost cascade", described(abort));
        assertEquals(2, refused.size());
        assertSame(abort, refused.get(0).original());
        assertSame(abort, refused.get(1).original());
        assertEquals(List.of("Doc#first:REVIEW-PUBLISH>PUBLISHED@1"), publish.calls);
        assertEquals(REVIEW, second.status());
    }

    /** A recovery action that catches the Error of its cascade aborts the call on the recovery's step. */
    @Test
    void aRecoveryActionThatCatchesAVirtualMachineErrorOfItsCascadeAbortsOnItsStep() {
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new GatewayException(DOWN);
        };
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new StackOverflowError();
        };
        discard.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH);
            } catch (StackOverflowError swallowed) {
                // The recovery goes on.
            }
            return ActionOutcome.ok();
        };
        Doc doc = ROOT.doc(DRAFT);
        TransitionAbortedException abort =
                assertThrows(TransitionAbortedException.class, () -> machine().execute(doc, SUBMIT));
        assertEquals("Doc/DocStatus DRAFT -DISCARD-> ARCHIVED of Doc#root, cause null, lost cascade",
                described(abort));
        assertEquals(DRAFT, doc.status());
    }

    /**
     * Whatever the policy, cascadeAll lets the Error of an element through at once, so no later element runs; the
     * action that catches it aborts on its own step, and none of the elements commits.
     */
    @Test
    void cascadeAllLetsAVirtualMachineErrorThroughAtOnceWhateverItsPolicy() {
        StackOverflowError overflow = new StackOverflowError();
        List<String> ends = new ArrayList<>();
        for (CascadePolicy policy : CascadePolicy.values()) {
            publish.calls.clear();
            List<Doc> peers = List.of(new Doc("p1", REVIEW), new Doc("p2", REVIEW), new Doc("p3", REVIEW));
            publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                if (ctx.entity() == peers.get(1)) {
                    throw overflow;
                }
                return ActionOutcome.ok();
            };
            AtomicReference<Throwable> caught = new AtomicReference<>();
            submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                try {
                    ctx.cascadeAll(DOCS, peers, PUBLISH, policy);
                } catch (Error swallowed) {
                    caught.set(swallowed);
                }
                return ActionOutcome.ok();
            };
            TransitionAbortedException abort = assertThrows(TransitionAbortedException.class,
                    () -> machine().execute(ROOT.doc(DRAFT), SUBMIT));
            assertSame(overflow, caught.get());
            ends.add(policy + ": " + described(abort) + ", ran " + publish.calls.size() + ", "
                    + peers.stream().map(Doc::status).toList());
        }
        assertEquals(List.of(
                "FAIL_FAST: Doc/DocStatus DRAFT -SUBMIT-> REVIEW of Doc#root, cause null, lost cascade, ran 2,"
                        + " [REVIEW, REVIEW, REVIEW]",
                "COLLECT: Doc/DocStatus DRAFT -SUBMIT-> REVIEW of Doc#root, cause null, lost cascade, ran 2,"
                        + " [REVIEW, REVIEW, REVIEW]"), ends);
    }

    /**
     * Under COLLECT, an element whose action caught the Error of its own cascade ends in the abort of its step, which
     * is no failure that COLLECT collects: the cascade stops there, and the root's action receives that abort.
     */
    @Test
    void anElementWhoseActionCaughtAVirtualMachineErrorStopsTheCollect() {
        List<Doc> peers = List.of(new Doc("p1", REVIEW), new Doc("p2", REVIEW), new Doc("p3", REVIEW));
        archive.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new StackOverflowError();
        };
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            if (ctx.entity() == peers.get(1)) {
                try {
                    ctx.cascade(DOCS, new Doc("q", PUBLISHED), ARCHIVE);
                } catch (StackOverflowError swallowed) {
                    // The element goes on.
                }
            }
            return ActionOutcome.ok();
        };
        AtomicReference<Throwable> caught = new AtomicReference<>();
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                ctx.cascadeAll(DOCS, peers, PUBLISH, CascadePolicy.COLLECT);
            } catch (RuntimeException failure) {
                caught.set(failure);
                throw failure;
            }
            return ActionOutcome.ok();
        };
        TransitionAbortedException abort = assertThrows(TransitionAbortedException.class,
                () -> machine().execute(ROOT.doc(DRAFT), SUBMIT));
        assertSame(abort, caught.get());
        assertEquals("Doc/DocStatus REVIEW -PUBLISH-> PUBLISHED of Doc#p2, cause null, lost cascade",
                described(abort));
        assertEquals(List.of("Doc#p1:REVIEW-PUBLISH>PUBLISHED@1", "Doc#p2:REVIEW-PUBLISH>PUBLISHED@1"),
                publish.calls);
        assertEquals(List.of(REVIEW, REVIEW, REVIEW), peers.stream().map(Doc::status).toList());
    }

    /**
     * A nested action that catches the Error of its cascade and then throws another failure ends the call in the
     * abort of its step that the lost Error left, which the root's action lets through.
     */
    @Test
    void anActionThatCatchesTheErrorAndThrowsAnotherFailureEndsInTheAbortOfItsStep() {
        archive.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new StackOverflowError();
        };
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                ctx.cascade(DOCS, new Doc("q", PUBLISHED), ARCHIVE);
            } catch (StackOverflowError swallowed) {
                throw new IllegalStateException("went on");
            }
            return ActionOutcome.ok();
        };
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH);
            return ActionOutcome.ok();
        };
        Doc doc = ROOT.doc(DRAFT);
        TransitionAbortedException abort =
                assertThrows(TransitionAbortedException.class, () -> machine().execute(doc, SUBMIT));
        assertEquals("Doc/DocStatus REVIEW -PUBLISH-> PUBLISHED of Doc#peer, cause null, lost cascade",
                described(abort));
        assertEquals(DRAFT, doc.status());
    }

    /**
     * A nested action that catches the Error of its cascade and then returns null, which the engine aborts on its own,
     * ends the call in the abort of its step that the lost Error left, recorded first, not in the engine's abort for
     * the null outcome.
     */
    @Test
    void anActionThatCatchesTheErrorAndReturnsNullEndsInTheAbortOfItsStep() {
        archive.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new StackOverflowError();
        };
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                ctx.cascade(DOCS, new Doc("q", PUBLISHED), ARCHIVE);
            } catch (StackOverflowError swallowed) {
                // The action goes on, and gives up.
            }
            return null;
        };
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH);
            return ActionOutcome.ok();
        };
        Doc doc = ROOT.doc(DRAFT);
        TransitionAbortedException abort =
                assertThrows(TransitionAbortedException.class, () -> machine().execute(doc, SUBMIT));
        assertEquals("Doc/DocStatus REVIEW -PUBLISH-> PUBLISHED of Doc#peer, cause null, lost cascade",
                described(abort));
        assertEquals(DRAFT, doc.status());
    }

    /**
     * The recovery action of a nested step catches the Error of its cascade and then throws another failure: the call
     * ends in the abort of the recovery's step that the lost Error left, not in the one that carries that failure.
     */
    @Test
    void aNestedRecoveryActionThatCatchesTheErrorAndThrowsAnotherFailureEndsInTheAbortOfItsStep() {
        archive.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new InternalError(JVM_BROKEN);
        };
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new GatewayException(DOWN);
        };
        discard.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            assertThrows(InternalError.class, () -> ctx.cascade(DOCS, new Doc("q", PUBLISHED), ARCHIVE));
            throw new IllegalStateException("went on");
        };
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            ctx.cascade(DOCS, PEER.doc(DRAFT), SUBMIT);
            return ActionOutcome.ok();
        };
        TransitionAbortedException abort = assertThrows(TransitionAbortedException.class,
                () -> machine().execute(ROOT.doc(REVIEW), PUBLISH));
        assertEquals("Doc/DocStatus DRAFT -DISCARD-> ARCHIVED of Doc#peer, cause null, lost cascade",
                described(abort));
    }

    /** A root's recovery action that catches the Error of its cascade and returns null ends in the same abort. */
    @Test
    void aRecoveryActionThatCatchesTheErrorAndReturnsNullEndsInTheAbortOfItsStep() {
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new InternalError(JVM_BROKEN);
        };
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new GatewayException(DOWN);
        };
        discard.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            assertThrows(InternalError.class, () -> ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH));
            return null;
        };
        TransitionAbortedException abort = assertThrows(TransitionAbortedException.class,
                () -> machine().execute(ROOT.doc(DRAFT), SUBMIT));
        assertEquals("Doc/DocStatus DRAFT -DISCARD-> ARCHIVED of Doc#root, cause null, lost cascade",
                described(abort));
    }

    /** What SUBMIT throws when its action and its recovery action DISCARD are these asynchronous ones. */
    private TransitionAbortedException abortOf(AsyncTransitionAction<Doc, DocStatus, DocTransition> submitting,
                                               AsyncTransitionAction<Doc, DocStatus, DocTransition> discarding) {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = StateGraph.define(DOCS)
                .initial(DRAFT).terminal(ARCHIVED).terminal(PUBLISHED)
                .statePolicy(DRAFT, "x").statePolicy(REVIEW, "x")
                .transition(SUBMIT, DRAFT, REVIEW).asyncAction(SUBMIT_ACTION.value(), submitting)
                    .failsOn(GatewayException.class).onFailure(DISCARD).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).action(PUBLISH_ACTION.value(), publish).endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).asyncAction(DISCARD_ACTION.value(), discarding).endTransition()
                .build();
        StateMachine<Doc, DocStatus, DocTransition> machine = StateMachines.from(graph)
                .state(Doc::status, Doc::setStatus).identity(Doc::id).asyncTimeout(Duration.ofSeconds(30)).build();
        return assertThrows(TransitionAbortedException.class, () -> machine.execute(ROOT.doc(DRAFT), SUBMIT));
    }

    /** A stage written by hand whose handle throws {@code failure}. */
    private static CompletionStage<ActionOutcome> throwingFromHandle(CallFailedException failure) {
        return new CompletableFuture<>() {
            @Override
            public <U> CompletableFuture<U> handle(BiFunction<? super ActionOutcome, Throwable, ? extends U> done) {
                throw failure;
            }
        };
    }

    /**
     * An asynchronous action, an edge's or a recovery's, that catches the Error of its cascade and returns a stage
     * whose handle throws the failure of another call ends in the abort of its step that the lost Error left.
     */
    @Test
    void anActionThatCatchesTheErrorAndReturnsAStageThatRefusesHandleEndsInTheAbortOfItsStep() {
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new InternalError(JVM_BROKEN);
        };
        AsyncTransitionAction<Doc, DocStatus, DocTransition> failing =
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                        CompletableFuture.failedFuture(new GatewayException(DOWN));
        TransitionAbortedException foreign = abortOf((TransitionContext<Doc, DocStatus, DocTransition> ctx) -> null,
                failing);
        AsyncTransitionAction<Doc, DocStatus, DocTransition> losing =
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                    assertThrows(InternalError.class, () -> ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH));
                    return throwingFromHandle(foreign);
                };
        assertEquals("Doc/DocStatus DRAFT -SUBMIT-> REVIEW of Doc#root, cause null, lost cascade",
                described(abortOf(losing, failing)));
        assertEquals("Doc/DocStatus DRAFT -DISCARD-> ARCHIVED of Doc#root, cause null, lost cascade",
                described(abortOf(failing, losing)));
    }

    /**
     * A poison stored before the Error stays the poison: the nested action caught the abort of its own cascade, then
     * threw the Error, which the root's action caught; the call ends in that first abort.
     */
    @Test
    void anEarlierPoisonStaysFirst() {
        archive.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            throw new IllegalStateException("archive failed");
        };
        AtomicReference<Throwable> first = new AtomicReference<>();
        publish.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                ctx.cascade(DOCS, new Doc("q", PUBLISHED), ARCHIVE);
            } catch (TransitionAbortedException aborted) {
                first.set(aborted);
            }
            throw new StackOverflowError();
        };
        submit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
            try {
                ctx.cascade(DOCS, PEER.doc(REVIEW), PUBLISH);
            } catch (StackOverflowError swallowed) {
                // The root goes on.
            }
            return ActionOutcome.ok();
        };
        TransitionAbortedException abort = assertThrows(TransitionAbortedException.class,
                () -> machine().execute(ROOT.doc(DRAFT), SUBMIT));
        assertSame(first.get(), abort);
        assertTrue(abort.getCause() instanceof IllegalStateException, String.valueOf(abort.getCause()));
    }

    /**
     * Once a cascadeAll accepted its identifier, every call it makes and every object it allocates, where a
     * StackOverflowError or an OutOfMemoryError can strike, is under a catch of any throwable whose first statement
     * condemns the call: the lookup of the machine, each element with its own checks, the gathering of an outcome
     * between two elements, the aggregate of a COLLECT and the copy of the outcomes. So an Error that strikes there,
     * after an element staged its hop, cannot leave the cascade unrecorded and let an action that catches it commit the
     * elements that ran. The callbacks run inside the elements' own catches, so none can make such an Error strike
     * there on purpose: the bytecode of cascadeEach shows it instead.
     */
    @Test
    void whateverACascadeAllRunsOnceItAcceptedItsIdentifierRunsUnderACatchThatCondemnsTheCall() throws Exception {
        MethodCode code = MethodCode.of(Transaction.class, "cascadeEach");
        List<String> outside = new ArrayList<>();
        boolean accepted = false;
        for (Instruction instruction : code.instructions()) {
            if (accepted && code.callsOrAllocatesOutsideACondemningCatch(instruction)) {
                outside.add(instruction.offset() + ": " + instruction.text());
            }
            accepted = accepted || instruction.text().equals("invokestatic requireTransition");
        }
        assertTrue(accepted, "cascadeEach no longer checks the identifier through requireTransition");
        assertEquals(List.of(), outside);
    }

    /**
     * The catch that poisons the call for an unknown facade condemns it first, as the catch of every cascade does, so
     * the call stays poisoned when an Error strikes while that poison is recorded, before it is stored.
     */
    @Test
    void theCatchThatPoisonsTheCallForAnUnknownFacadeCondemnsItFirst() throws Exception {
        MethodCode code = MethodCode.of(Transaction.class, "cascadeKeyFor");
        List<String> handlers = code.handlers().stream().map((Handler handler) -> handler.type()
                + (code.condemnsFirst(handler) ? " condemns the call first" : " records the poison first")).toList();
        assertEquals(List.of("Class io/github/graphmaquina/error/StateMachineException condemns the call first"),
                handlers);
    }

    /**
     * Real overflows: a chain of cells far deeper than a thread of 256 KiB holds, each of whose actions catches the
     * Error of its cascade and returns ok, runs under paddings that move where the stack runs out, into the engine's
     * own recording of a failure too. A cascade that overflows before it accepted its arguments, before it reads the
     * next cell's identity, poisons nothing, as a refused argument does, and the root may then commit. Once a cascade
     * read the next cell's identity, the root never returns, and no cell commits.
     */
    @Test
    void anOverflowThatAnActionCatchesOnceItsCascadeStartedNeverLetsTheRootCommit() throws InterruptedException {
        List<String> violations = new ArrayList<>();
        int started = 0;
        for (int padding = 0; padding < 60; padding++) {
            StateMachine<Cell, CellStatus, CellTransition> cells = CellChains.cells(padding, true, Integer.MAX_VALUE);
            warmUp(cells);
            Cell[] chain = CellChains.chain(200_000);
            AtomicReference<Outcome<Cell, CellStatus, CellTransition>> outcome = new AtomicReference<>();
            Throwable thrown = CellChains.onStack(256 * 1024,
                    () -> outcome.set(cells.execute(chain[0], CellTransition.GO)));
            Optional<Cell> caughtOnceStarted = caughtOnceStarted(chain);
            if (caughtOnceStarted.isEmpty()) {
                continue;
            }
            started++;
            long done = Stream.of(chain).filter((Cell cell) -> cell.status() == CellStatus.DONE).count();
            if (outcome.get() != null || done > 0) {
                violations.add(overflowViolation(padding, caughtOnceStarted.get(), outcome.get(), thrown, done));
            }
        }
        assertEquals(List.of(), firstThree(violations));
        assertTrue(started > 0, "no action caught the Error of a cascade that had started");
    }

    private static void warmUp(StateMachine<Cell, CellStatus, CellTransition> cells) {
        for (int warm = 0; warm < 50; warm++) {
            cells.execute(CellChains.chain(3)[0], CellTransition.GO);
        }
    }

    /** The first cell that caught the Error of a cascade whose next cell had already been identified, if any. */
    private static Optional<Cell> caughtOnceStarted(Cell[] chain) {
        Optional<Cell> caughtOnceStarted = Optional.empty();
        for (int index = 0; index + 1 < chain.length && caughtOnceStarted.isEmpty(); index++) {
            if (chain[index].caught && chain[index + 1].identified) {
                caughtOnceStarted = Optional.of(chain[index]);
            }
        }
        return caughtOnceStarted;
    }

    private static String overflowViolation(int padding, Cell caughtOnceStarted,
            Outcome<Cell, CellStatus, CellTransition> outcome, Throwable thrown, long done) {
        return "padding " + padding + ": " + caughtOnceStarted + " caught the Error of a"
                + " cascade that read the next cell's identity, yet the root " + (outcome != null
                ? "returned " + outcome.code() : "threw " + thrown) + " and " + done + " cells are DONE";
    }

    private static List<String> firstThree(List<String> violations) {
        return violations.size() > 3 ? violations.subList(0, 3) : violations;
    }

    /** An instruction of a method: its offset, and its mnemonic followed by the member or class it names, if any. */
    private record Instruction(int offset, String text) {

        /** Whether it calls a method or allocates, where a StackOverflowError or an OutOfMemoryError can strike. */
        boolean callsOrAllocates() {
            String mnemonic = text.split(" ", 2)[0];
            return mnemonic.startsWith("invoke") || mnemonic.equals("new") || mnemonic.endsWith("newarray");
        }
    }

    /** A row of an exception table: the offsets it covers, {@code to} excluded, its handler's, and what it catches. */
    private record Handler(int from, int to, int target, String type) {

        /** Whether the row covers {@code offset}. */
        boolean covers(int offset) {
            return from <= offset && offset < to;
        }

        /** Whether the row catches any throwable. */
        boolean catchesAnyThrowable() {
            return type.equals("any") || type.equals("Class java/lang/Throwable");
        }
    }

    /** The code of a method of the compiled main classes as {@code javap -c} prints it, and its exception table. */
    private record MethodCode(List<Instruction> instructions, List<Handler> handlers) {

        private static final Pattern INSTRUCTION = Pattern.compile("\\s+(\\d+): ([a-z][a-z0-9_]*)\\s*(.*)");
        private static final Pattern HANDLER = Pattern.compile("\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(.+)");

        /** The code of the only method of {@code type} named {@code name}. */
        static MethodCode of(Class<?> type, String name) throws IOException, URISyntaxException {
            List<String> lines = javapListing(type);
            List<Integer> declarations = new ArrayList<>();
            for (int index = 0; index < lines.size(); index++) {
                String line = lines.get(index);
                if (declaresMethod(line, name)) {
                    declarations.add(index);
                }
            }
            assertEquals(1, declarations.size(), "methods named " + name + " in " + type.getName());
            return parse(lines, declarations.get(0) + 1);
        }

        /** The lines {@code javap -c -p} prints for the compiled {@code type}. */
        private static List<String> javapListing(Class<?> type) throws URISyntaxException {
            Path classes = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
            StringWriter out = new StringWriter();
            StringWriter err = new StringWriter();
            int code = ToolProvider.findFirst("javap").orElseThrow().run(new PrintWriter(out), new PrintWriter(err),
                    "-c", "-p", "-cp", classes.toString(), type.getName());
            assertEquals(0, code, "javap " + type.getName() + ": " + err);
            return out.toString().lines().toList();
        }

        /** Whether {@code line} declares the method {@code name}, as the listing indents a member. */
        private static boolean declaresMethod(String line, String name) {
            return line.startsWith("  ") && !line.startsWith("   ") && line.contains(" " + name + "(")
                    && line.endsWith(");");
        }

        /** The instructions and the exception table of the listing from line {@code first} to its blank line. */
        private static MethodCode parse(List<String> lines, int first) {
            List<Instruction> instructions = new ArrayList<>();
            List<Handler> handlers = new ArrayList<>();
            boolean table = false;
            for (int index = first; index < lines.size() && !lines.get(index).isEmpty(); index++) {
                String line = lines.get(index);
                table = table || line.trim().equals("Exception table:");
                addRow(line, table, instructions, handlers);
            }
            return new MethodCode(instructions, handlers);
        }

        /** Adds the instruction or the exception table row that {@code line} holds, if it holds one. */
        private static void addRow(String line, boolean table, List<Instruction> instructions,
                List<Handler> handlers) {
            Matcher instruction = INSTRUCTION.matcher(line);
            Matcher handler = HANDLER.matcher(line);
            if (!table && instruction.matches()) {
                instructions.add(new Instruction(Integer.parseInt(instruction.group(1)),
                        instruction.group(2) + named(instruction.group(3))));
            } else if (table && handler.matches()) {
                handlers.add(new Handler(Integer.parseInt(handler.group(1)), Integer.parseInt(handler.group(2)),
                        Integer.parseInt(handler.group(3)), handler.group(4).trim()));
            }
        }

        /**
         * What javap's comment on an instruction's operands names, without its kind and its descriptor, after a space:
         * {@code " requireTransition"} for {@code #12 // Method requireTransition:(...)V}; empty without a comment.
         */
        private static String named(String operands) {
            int comment = operands.indexOf("// ");
            if (comment < 0) {
                return "";
            }
            String member = operands.substring(comment + 3);
            member = member.substring(member.indexOf(' ') + 1);
            int descriptor = member.indexOf(':');
            return " " + (descriptor < 0 ? member : member.substring(0, descriptor));
        }

        /** Whether {@code instruction} calls or allocates where no handler of any throwable condemns the call first. */
        boolean callsOrAllocatesOutsideACondemningCatch(Instruction instruction) {
            return instruction.callsOrAllocates() && !condemnedAt(instruction.offset());
        }

        /** Whether a handler of any throwable that condemns the call first covers {@code offset}. */
        boolean condemnedAt(int offset) {
            for (Handler handler : handlers) {
                if (handler.covers(offset) && condemnsFirst(handler) && handler.catchesAnyThrowable()) {
                    return true;
                }
            }
            return false;
        }

        /** Whether {@code handler}, once it stored what it caught, first stores true into condemned. */
        boolean condemnsFirst(Handler handler) {
            List<String> first = firstFourFrom(handler.target());
            return first.size() == 4 && first.get(0).startsWith("astore")
                    && first.subList(1, 4).equals(List.of("aload_0", "iconst_1", "putfield condemned"));
        }

        /** The texts of the first four instructions at or after {@code target}. */
        private List<String> firstFourFrom(int target) {
            List<String> first = new ArrayList<>();
            for (Instruction instruction : instructions) {
                if (instruction.offset() >= target && first.size() < 4) {
                    first.add(instruction.text());
                }
            }
            return first;
        }
    }
}
