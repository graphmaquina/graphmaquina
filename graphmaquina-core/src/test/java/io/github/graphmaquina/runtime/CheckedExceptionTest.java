package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocParts.ARCHIVE_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.CAN_SUBMIT_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.DISCARD_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.NOTIFY_HOOK;
import static io.github.graphmaquina.fixtures.DocParts.RULE;
import static io.github.graphmaquina.fixtures.DocParts.SUBMIT_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedTexts.DECLINED;
import static io.github.graphmaquina.runtime.GivenReasons.INVARIANT_BROKEN;
import static io.github.graphmaquina.runtime.GivenReasons.LEDGER_DOWN;
import static io.github.graphmaquina.runtime.GivenReasons.METRICS_DOWN;
import static io.github.graphmaquina.runtime.GivenReasons.UPLOAD_FAILED;
import static io.github.graphmaquina.runtime.Role.OBSERVER;
import static io.github.graphmaquina.runtime.Role.OTHER;
import static io.github.graphmaquina.runtime.Role.WATCHED;
import static io.github.graphmaquina.runtime.ThrownNames.CAUSED_BY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.ActionRecord;
import io.github.graphmaquina.api.ActionStatus;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeStatus;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.Reaction;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.WatchCondition;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.error.CommitFailedException;
import io.github.graphmaquina.error.StateMachineException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.fixtures.Sneaky;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.UndeclaredThrowableException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.Test;

/**
 * Checked exceptions that callbacks throw without declaring them, as Kotlin, Groovy and Lombok's
 * {@code @SneakyThrows} compile to. Each one takes the route an unchecked exception from the same callback takes.
 * An {@code Error} is never routed: thrown by a callback it propagates unchanged, while one that completes a stage
 * is the cause of a technical abort. An engine exception from an action or a guard is never routed either: bare or
 * wrapped however deeply, thrown or completing a stage, it aborts the call and becomes its cause. An action that
 * throws a chain of wrappers looping back on itself still ends in a technical abort.
 */
class CheckedExceptionTest {

    private static StateMachine<Doc, DocStatus, DocTransition> standalone(
            GraphDefinition<Doc, DocStatus, DocTransition> graph) {
        return StateMachines.from(graph).state(Doc::status, Doc::setStatus).asyncTimeout(Duration.ofSeconds(5)).build();
    }

    /**
     * Docs that watch docs. An observer in PUBLISHED, found through {@code ownerOf}, reacts to a doc that moves when
     * {@code rule} holds, and archives itself through {@code archive}.
     */
    private static MachineRegistry watching(Function<Doc, Optional<Doc>> ownerOf,
                                            WatchCondition<Doc, Doc, DocStatus, DocTransition> rule,
                                            TransitionAction<Doc, DocStatus, DocTransition> archive) {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).action(ARCHIVE_ACTION.value(), archive).endTransition()
                .watch(PUBLISHED, DOCS, (Doc doc) -> List.of(doc), ownerOf)
                    .when(RULE.value(), rule).execute(ARCHIVE)
                    .endWatch()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .build();
    }

    private static List<ActionStatus> statuses(List<ActionRecord> journal) {
        return journal.stream().map(ActionRecord::status).toList();
    }

    /**
     * Runs the calls one after the other on a fresh thread, as a pooled thread would, so that a marker a regression
     * leaks stays there. Each call ends as its outcome's status, or as the very throwable it threw.
     */
    private static List<Object> onOneThread(List<Supplier<Outcome<Doc, DocStatus, DocTransition>>> calls)
            throws Exception {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            return thread.submit(() -> {
                List<Object> ends = new ArrayList<>();
                for (Supplier<Outcome<Doc, DocStatus, DocTransition>> call : calls) {
                    try {
                        ends.add(call.get().status());
                    } catch (Throwable thrown) {
                        ends.add(thrown);
                    }
                }
                return ends;
            }).get();
        }
    }

    /** Nests {@code inner} in {@code depth} CompletionExceptions, each named after its level; returns the outermost. */
    private static CompletionException nested(int depth, Throwable inner) {
        CompletionException wrapped = new CompletionException("level 1", inner);
        for (int level = 2; level <= depth; level++) {
            wrapped = new CompletionException("level " + level, wrapped);
        }
        return wrapped;
    }

    /**
     * Two CompletionExceptions, each the cause of the other. No public constructor leaves the cause unset for
     * initCause to close the loop later, and a subclass is not the exact class the engine unwraps, so the pair is
     * written with the inner one's cause replaced by the outer one and read back: the stream refers to the outer one
     * again, which closes the loop.
     */
    private static CompletionException cycle() throws IOException, ClassNotFoundException {
        RuntimeException placeholder = new RuntimeException("stands for the outer wrapper");
        CompletionException outer = new CompletionException("outer", new CompletionException("inner", placeholder));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes) {
            {
                enableReplaceObject(true);
            }

            @Override
            protected Object replaceObject(Object written) {
                return written == placeholder ? outer : written;
            }
        }) {
            out.writeObject(outer);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (CompletionException) in.readObject();
        }
    }

    @Test
    void aCheckedExceptionListedInFailsOnTakesTheFailureRoute() {
        IOException upload = new IOException(UPLOAD_FAILED);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(SUBMIT_ACTION.value(), (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw Sneaky.raise(upload);
                        })
                        .failsOn(IOException.class).onFailure(DISCARD)));
        Doc doc = new Doc("1", DRAFT);
        Outcome.Failed<?, ?, ?> failed = assertInstanceOf(Outcome.Failed.class, machine.execute(doc, SUBMIT));
        assertSame(upload, failed.cause().orElseThrow());
        assertEquals("IOException: upload failed", failed.reason());
        assertEquals(ARCHIVED, doc.status());
    }

    @Test
    void aCheckedExceptionNotListedIsATechnicalAbortCarryingIt() {
        IOException upload = new IOException(UPLOAD_FAILED);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(SUBMIT_ACTION.value(), (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw Sneaky.raise(upload);
                        })));
        Doc doc = new Doc("1", DRAFT);
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(doc, SUBMIT));
        assertSame(upload, error.getCause());
        assertEquals(List.of(ActionStatus.THREW), statuses(error.journal()));
        assertEquals(DRAFT, doc.status());
    }

    /** Thrown by process() itself, before any stage exists, it is classified like a stage that failed with it. */
    @Test
    void anAsynchronousActionThatThrowsACheckedExceptionTakesTheFailureRoute() {
        IOException upload = new IOException(UPLOAD_FAILED);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .asyncAction(SUBMIT_ACTION.value(), (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw Sneaky.raise(upload);
                        })
                        .failsOn(IOException.class).onFailure(DISCARD)));
        Doc doc = new Doc("1", DRAFT);
        Outcome.Failed<?, ?, ?> failed = assertInstanceOf(Outcome.Failed.class, machine.execute(doc, SUBMIT));
        assertSame(upload, failed.cause().orElseThrow());
        assertEquals(ARCHIVED, doc.status());
    }

    @Test
    void aGuardThatThrowsACheckedExceptionIsATechnicalAbort() {
        IOException quota = new IOException("quota service down");
        StateMachine<Doc, DocStatus, DocTransition> sync = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .guard(CAN_SUBMIT_GUARD.value(), (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw Sneaky.raise(quota);
                        })));
        StateMachine<Doc, DocStatus, DocTransition> async = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .asyncGuard(CAN_SUBMIT_GUARD.value(), (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw Sneaky.raise(quota);
                        })));
        for (StateMachine<Doc, DocStatus, DocTransition> machine : List.of(sync, async)) {
            Doc doc = new Doc("1", DRAFT);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> machine.execute(doc, SUBMIT));
            assertSame(quota, error.getCause());
            assertEquals(DRAFT, doc.status());
        }
    }

    @Test
    void aHookThatThrowsACheckedExceptionIsAnAfterCommitException() {
        IOException mail = new IOException("mail server down");
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .afterCommit(NOTIFY_HOOK.value(), (Doc doc) -> {
                            throw Sneaky.raise(mail);
                        })));
        Doc doc = new Doc("1", DRAFT);
        AfterCommitException error = assertThrows(AfterCommitException.class, () -> machine.execute(doc, SUBMIT));
        assertSame(mail, error.getCause());
        assertEquals(NOTIFY_HOOK, error.hook());
        assertEquals(REVIEW, doc.status());
    }

    /** The checked exception is contained like any other: logged as a warning that carries it, the call unchanged. */
    @Test
    void anObserverThatThrowsACheckedExceptionChangesNothing() {
        IOException metrics = new IOException(METRICS_DOWN);
        try (LibraryLog log = LibraryLog.capture();
             MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(
                        docs(UnaryOperator.<TransitionBuilder<Doc, DocStatus, DocTransition>>identity()))
                        .state(Doc::status, Doc::setStatus).identity(Doc::id))
                .observer(new MachineObserver() {
                    @Override
                    public void onCompleted(MachineCall call, Outcome<?, ?, ?> outcome, Duration elapsed) {
                        throw Sneaky.raise(metrics);
                    }
                })
                .build()) {
            Doc doc = new Doc("1", DRAFT);
            assertEquals(OutcomeStatus.APPLIED, registry.of(DOCS).execute(doc, SUBMIT).status());
            assertEquals(REVIEW, doc.status());
            List<LogRecord> logged = log.records();
            assertEquals(1, logged.size());
            assertEquals(Level.WARNING, logged.get(0).getLevel());
            assertTrue(logged.get(0).getMessage().endsWith(" threw in onCompleted for Doc/DocStatus SUBMIT"),
                    logged.get(0).getMessage());
            assertSame(metrics, logged.get(0).getThrown());
        }
    }

    @Test
    void aSetterThatThrowsACheckedExceptionIsACommitFailure() {
        IOException flush = new IOException("flush failed");
        StateMachine<Doc, DocStatus, DocTransition> machine = StateMachines.from(
                        docs(UnaryOperator.<TransitionBuilder<Doc, DocStatus, DocTransition>>identity()))
                .state(Doc::status, (Doc doc, DocStatus status) -> {
                    throw Sneaky.raise(flush);
                })
                .build();
        Doc doc = new Doc("1", DRAFT);
        CommitFailedException error = assertThrows(CommitFailedException.class, () -> machine.execute(doc, SUBMIT));
        assertSame(flush, error.getCause());
        assertEquals(List.of(), error.applied());
        assertEquals(Optional.of(doc), error.failedEntity());
        assertEquals(List.of(), error.pending());
        assertEquals(DRAFT, doc.status());
    }

    /** The call whose commit triggered the reaction returns normally: the reaction reports the failure. */
    @Test
    void aReactionWhoseActionThrowsACheckedExceptionIsAnAbortedReaction() {
        IOException approval = new IOException("approval service down");
        Doc observer = OBSERVER.doc(PUBLISHED);
        Doc watched = WATCHED.doc(DRAFT);
        try (MachineRegistry registry = watching(
                (Doc moved) -> moved == watched ? Optional.of(observer) : Optional.<Doc>empty(),
                (Doc doc, Collection<? extends Doc> peers, PeerView<Doc, DocStatus, DocTransition> view) -> true,
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                    throw Sneaky.raise(approval);
                })) {
            Outcome.Applied<?, ?, ?> applied = assertInstanceOf(Outcome.Applied.class,
                    registry.of(DOCS).execute(watched, SUBMIT));
            Reaction.Aborted aborted = assertInstanceOf(Reaction.Aborted.class, applied.reactions().get(0));
            TransitionAbortedException cause = assertInstanceOf(TransitionAbortedException.class, aborted.cause());
            assertSame(approval, cause.getCause());
            assertEquals(REVIEW, watched.status());
            assertEquals(PUBLISHED, observer.status());
        }
    }

    /**
     * A watch condition runs while its reevaluation resolves, so a checked exception it throws aborts that reevaluation
     * in RESOLVE, and the aborted reaction carries the abort. An owner lookup runs before any reevaluation, in the
     * commit's dispatch, so its checked exception still arrives wrapped in UndeclaredThrowableException, because
     * {@code Reaction.Aborted} carries a RuntimeException.
     */
    @Test
    void aWatchConditionOrOwnerLookupThatThrowsACheckedExceptionIsAnAbortedReaction() {
        IOException lookup = new IOException("directory down");
        Doc observer = OBSERVER.doc(PUBLISHED);
        Doc watched = WATCHED.doc(DRAFT);
        TransitionAction<Doc, DocStatus, DocTransition> archive =
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok();
        try (MachineRegistry condition = watching(
                (Doc moved) -> moved == watched ? Optional.of(observer) : Optional.<Doc>empty(),
                (Doc doc, Collection<? extends Doc> peers, PeerView<Doc, DocStatus, DocTransition> view) -> {
                    throw Sneaky.raise(lookup);
                }, archive);
             MachineRegistry owner = watching(
                (Doc moved) -> {
                    throw Sneaky.raise(lookup);
                },
                (Doc doc, Collection<? extends Doc> peers, PeerView<Doc, DocStatus, DocTransition> view) -> true,
                archive)) {
            watched.setStatus(DRAFT);
            Outcome.Applied<?, ?, ?> byCondition = assertInstanceOf(Outcome.Applied.class,
                    condition.of(DOCS).execute(watched, SUBMIT));
            Reaction.Aborted conditionReaction =
                    assertInstanceOf(Reaction.Aborted.class, byCondition.reactions().get(0));
            TransitionAbortedException abort =
                    assertInstanceOf(TransitionAbortedException.class, conditionReaction.cause());
            assertEquals(CallPhase.RESOLVE, abort.phase());
            assertSame(lookup, abort.getCause());
            watched.setStatus(DRAFT);
            Outcome.Applied<?, ?, ?> byOwner = assertInstanceOf(Outcome.Applied.class,
                    owner.of(DOCS).execute(watched, SUBMIT));
            Reaction.Aborted ownerReaction = assertInstanceOf(Reaction.Aborted.class, byOwner.reactions().get(0));
            UndeclaredThrowableException wrapped =
                    assertInstanceOf(UndeclaredThrowableException.class, ownerReaction.cause());
            assertSame(lookup, wrapped.getUndeclaredThrowable());
            assertEquals(REVIEW, watched.status());
            assertEquals(PUBLISHED, observer.status());
        }
    }

    /**
     * Pins the policy rather than a bug: an Error from a root callback is never routed nor wrapped, and the thread
     * that ran the root can run another one.
     */
    @Test
    void anErrorFromARootActionPropagatesUnchanged() {
        AssertionError broken = new AssertionError(INVARIANT_BROKEN);
        Doc doc = new Doc("1", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(SUBMIT_ACTION.value(), (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            if (ctx.entity() == doc) {
                                throw broken;
                            }
                            return ActionOutcome.ok();
                        })
                        .failsOn(IllegalStateException.class).onFailure(DISCARD)));
        assertSame(broken, assertThrows(AssertionError.class, () -> machine.execute(doc, SUBMIT)));
        assertEquals(DRAFT, doc.status());
        assertInstanceOf(Outcome.Applied.class, machine.execute(new Doc("2", DRAFT), SUBMIT));
    }

    /**
     * Pins the policy at hook depth: a hook runs after phase 2 and after the marker was released, so its Error
     * propagates unchanged, its own hop stays written, and the same thread runs the next transition.
     */
    @Test
    void anErrorFromAHookPropagatesUnchangedAfterTheCommit() throws Exception {
        AssertionError broken = new AssertionError("ledger invariant broken");
        Doc doc = new Doc("1", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .afterCommit(NOTIFY_HOOK.value(), (Doc committed) -> {
                            if (committed == doc) {
                                throw broken;
                            }
                        })));
        List<Object> ends = onOneThread(List.<Supplier<Outcome<Doc, DocStatus, DocTransition>>>of(
                () -> machine.execute(doc, SUBMIT), () -> machine.execute(new Doc("2", DRAFT), SUBMIT)));
        assertSame(broken, ends.get(0));
        assertEquals(OutcomeStatus.APPLIED, ends.get(1));
        assertEquals(REVIEW, doc.status());
    }

    /** Pins the policy at observer depth: the same as for a hook, an observer's end event coming last. */
    @Test
    void anErrorFromAnObserverPropagatesUnchangedAfterTheCommit() throws Exception {
        AssertionError broken = new AssertionError("audit invariant broken");
        Doc doc = new Doc("1", DRAFT);
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(
                        docs(UnaryOperator.<TransitionBuilder<Doc, DocStatus, DocTransition>>identity()))
                        .state(Doc::status, Doc::setStatus).identity(Doc::id))
                .observer(new MachineObserver() {
                    @Override
                    public void onCompleted(MachineCall call, Outcome<?, ?, ?> outcome, Duration elapsed) {
                        if (outcome.entity() == doc) {
                            throw broken;
                        }
                    }
                })
                .build()) {
            StateMachine<Doc, DocStatus, DocTransition> docs = registry.of(DOCS);
            List<Object> ends = onOneThread(List.<Supplier<Outcome<Doc, DocStatus, DocTransition>>>of(
                    () -> docs.execute(doc, SUBMIT), () -> docs.execute(new Doc("2", DRAFT), SUBMIT)));
            assertSame(broken, ends.get(0));
            assertEquals(OutcomeStatus.APPLIED, ends.get(1));
            assertEquals(REVIEW, doc.status());
        }
    }

    /**
     * Pins the policy at watch-condition depth: the reaction does not catch an Error, so it propagates unchanged out
     * of the call whose commit triggered it. That commit stays, the reaction writes nothing, and the same thread runs
     * the next transition.
     */
    @Test
    void anErrorFromAWatchConditionPropagatesUnchangedAndTheReactionWritesNothing() throws Exception {
        AssertionError broken = new AssertionError("rule invariant broken");
        Doc observer = OBSERVER.doc(PUBLISHED);
        Doc watched = WATCHED.doc(DRAFT);
        try (MachineRegistry registry = watching(
                (Doc moved) -> moved == watched ? Optional.of(observer) : Optional.<Doc>empty(),
                (Doc doc, Collection<? extends Doc> peers, PeerView<Doc, DocStatus, DocTransition> view) -> {
                    throw broken;
                },
                (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())) {
            StateMachine<Doc, DocStatus, DocTransition> docs = registry.of(DOCS);
            List<Object> ends = onOneThread(List.<Supplier<Outcome<Doc, DocStatus, DocTransition>>>of(
                    () -> docs.execute(watched, SUBMIT), () -> docs.execute(OTHER.doc(DRAFT), SUBMIT)));
            assertSame(broken, ends.get(0));
            assertEquals(OutcomeStatus.APPLIED, ends.get(1));
            assertEquals(REVIEW, watched.status());
            assertEquals(PUBLISHED, observer.status());
        }
    }

    /**
     * An engine exception that is not a failure of the call is a cause like any other, on every path that brings it
     * back from an action or a guard: thrown bare or in a CompletionException or an ExecutionException, by a
     * synchronous or an asynchronous action or guard or by a recovery action, or completing a stage.
     */
    @Test
    void anEngineExceptionFromACallbackAbortsTheCallOnEveryPath() {
        StateMachineException engine = new StateMachineException("the ledger refused the entry");
        Map<String, GraphDefinition<Doc, DocStatus, DocTransition>> paths = new LinkedHashMap<>();
        addActionPaths(paths, engine);
        addGuardPaths(paths, engine);
        paths.put("recovery action, in CompletionException",
                graphWhoseRecoveryActionThrows(() -> new CompletionException(engine)));
        assertEveryPathAbortsCausedByTheEngineException(paths, engine);
    }

    private static void addActionPaths(Map<String, GraphDefinition<Doc, DocStatus, DocTransition>> paths,
            StateMachineException engine) {
        paths.put("sync action, bare", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw engine;
                        })));
        paths.put("sync action, in CompletionException", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw new CompletionException(engine);
                        })));
        paths.put("sync action, in ExecutionException", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw Sneaky.raise(new ExecutionException(engine));
                        })));
        paths.put("async action before its stage, in CompletionException", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncAction(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw new CompletionException(engine);
                        })));
        paths.put("async action, completing its stage", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncAction(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                CompletableFuture.failedFuture(engine))));
        paths.put("async action, completing its stage in CompletionException", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncAction(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                CompletableFuture.failedFuture(new CompletionException(engine)))));
    }

    private static void addGuardPaths(Map<String, GraphDefinition<Doc, DocStatus, DocTransition>> paths,
            StateMachineException engine) {
        paths.put("sync guard, bare", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.guard(CAN_SUBMIT_GUARD.value(),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw engine;
                        })));
        paths.put("sync guard, in CompletionException", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.guard(CAN_SUBMIT_GUARD.value(),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw new CompletionException(engine);
                        })));
        paths.put("async guard before its stage, in CompletionException", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncGuard(CAN_SUBMIT_GUARD.value(),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw new CompletionException(engine);
                        })));
        paths.put("async guard, completing its stage", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncGuard(CAN_SUBMIT_GUARD.value(),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                                CompletableFuture.failedFuture(engine))));
    }

    /** SUBMIT is declined and routes to DISCARD, whose action throws what {@code thrown} makes. */
    private static GraphDefinition<Doc, DocStatus, DocTransition> graphWhoseRecoveryActionThrows(
            Supplier<RuntimeException> thrown) {
        return docStates()
                .transition(SUBMIT, DRAFT, REVIEW)
                    .action(SUBMIT_ACTION.value(), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                            ActionOutcome.failed(DECLINED))
                    .onFailure(DISCARD).endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED)
                    .action(DISCARD_ACTION.value(), (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        throw thrown.get();
                    }).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
    }

    /** Every path ends in the abort of its call, whose cause is the engine exception, and leaves the doc in DRAFT. */
    private static void assertEveryPathAbortsCausedByTheEngineException(
            Map<String, GraphDefinition<Doc, DocStatus, DocTransition>> paths, StateMachineException engine) {
        List<String> ends = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        for (Map.Entry<String, GraphDefinition<Doc, DocStatus, DocTransition>> path : paths.entrySet()) {
            Doc doc = new Doc("1", DRAFT);
            String end;
            try {
                end = standalone(path.getValue()).execute(doc, SUBMIT).status().name();
            } catch (StateMachineException thrown) {
                end = thrown == engine ? "the engine exception itself" : thrown.getClass().getSimpleName()
                        + CAUSED_BY + (thrown.getCause() == engine ? "the engine exception" : thrown.getCause());
            }
            ends.add(path.getKey() + ": " + end + ", " + doc.status());
            expected.add(path.getKey() + ": TransitionAbortedException caused by the engine exception, DRAFT");
        }
        assertEquals(expected, ends);
    }

    /**
     * An engine exception from another call is never this call's failure. An action that joins another machine's
     * failing asynchronous call aborts its own call, whose details describe it, with the other call's abort as cause.
     */
    @Test
    void anEngineExceptionFromAnotherCallBecomesTheCauseOfThisCallsAbort() {
        IllegalStateException ledger = new IllegalStateException(LEDGER_DOWN);
        StateMachine<Doc, DocStatus, DocTransition> other = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw ledger;
                        })));
        Doc elsewhere = new Doc("2", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            other.async().execute(elsewhere, SUBMIT).join();
                            return ActionOutcome.ok();
                        })));
        Doc doc = new Doc("1", DRAFT);
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(doc, SUBMIT));
        assertSame(doc, error.details().entity());
        assertSame(doc, error.call().entity());
        TransitionAbortedException otherFailure = assertInstanceOf(TransitionAbortedException.class, error.getCause());
        assertSame(elsewhere, otherFailure.details().entity());
        assertSame(ledger, otherFailure.getCause());
        assertEquals(DRAFT, doc.status());
        assertEquals(DRAFT, elsewhere.status());
    }

    /**
     * An engine exception is found as the cause however deeply it is wrapped: inside 10,000 nested
     * CompletionExceptions, far more than the 16 hops the unwrap was once bounded to, on every path.
     */
    @Test
    void anEngineExceptionIsTheCauseHoweverDeeplyItIsWrapped() {
        StateMachineException engine = new StateMachineException("the ledger refused the entry");
        CompletionException deep = nested(10_000, engine);
        Map<String, GraphDefinition<Doc, DocStatus, DocTransition>> paths = new LinkedHashMap<>();
        addDeepActionPaths(paths, deep);
        addDeepGuardPaths(paths, deep);
        paths.put("recovery action", graphWhoseRecoveryActionThrows(() -> deep));
        assertEveryPathAbortsCausedByTheEngineException(paths, engine);
    }

    private static void addDeepActionPaths(Map<String, GraphDefinition<Doc, DocStatus, DocTransition>> paths,
            CompletionException deep) {
        paths.put("sync action", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw deep;
                        })));
        paths.put("async action before its stage", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncAction(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw deep;
                        })));
        paths.put("async action, completing its stage", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncAction(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                CompletableFuture.failedFuture(deep))));
    }

    private static void addDeepGuardPaths(Map<String, GraphDefinition<Doc, DocStatus, DocTransition>> paths,
            CompletionException deep) {
        paths.put("sync guard", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.guard(CAN_SUBMIT_GUARD.value(),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw deep;
                        })));
        paths.put("async guard before its stage", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncGuard(CAN_SUBMIT_GUARD.value(),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw deep;
                        })));
        paths.put("async guard, completing its stage", docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncGuard(CAN_SUBMIT_GUARD.value(),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) ->
                                CompletableFuture.failedFuture(deep))));
    }

    /**
     * A chain of wrappers that loops back on itself still ends the unwrap, at the first wrapper the walk reaches a
     * second time: here the one the action threw, which becomes the cause of a technical abort. The call runs under a
     * timeout, so an unwrap that never ends fails the test instead of hanging the build.
     */
    @Test
    void aCycleOfWrappersStillEndsAsATechnicalAbort() throws Exception {
        CompletionException cycle = cycle();
        assertSame(cycle, cycle.getCause().getCause(), "the two wrappers must be each other's cause");
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION.value(),
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw cycle;
                        })));
        Doc doc = new Doc("1", DRAFT);
        TransitionAbortedException error = assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> assertThrows(TransitionAbortedException.class, () -> machine.execute(doc, SUBMIT)));
        assertSame(cycle, error.getCause());
        assertEquals(DRAFT, doc.status());
    }

    /**
     * Pins the documented asymmetry: the runtime learns of an Error that completes a stage only through the stage,
     * so it reports it as the cause of a technical abort.
     */
    @Test
    void anErrorThatCompletesAStageIsATechnicalAbort() {
        AssertionError broken = new AssertionError(INVARIANT_BROKEN);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .asyncAction(SUBMIT_ACTION.value(), (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                                CompletableFuture.failedFuture(broken))));
        Doc doc = new Doc("1", DRAFT);
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(doc, SUBMIT));
        assertSame(broken, error.getCause());
        assertEquals(DRAFT, doc.status());
    }
}
