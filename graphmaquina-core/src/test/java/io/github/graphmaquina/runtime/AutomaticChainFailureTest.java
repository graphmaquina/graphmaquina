package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.AccountGraphs.machine;
import static io.github.graphmaquina.fixtures.AccountGraphs.onboarding;
import static io.github.graphmaquina.fixtures.AccountStatus.FLAGGED;
import static io.github.graphmaquina.fixtures.AccountStatus.INFO_SET;
import static io.github.graphmaquina.fixtures.AccountStatus.NEW;
import static io.github.graphmaquina.fixtures.AccountTransition.COMPLETE_ADDRESS;
import static io.github.graphmaquina.fixtures.AccountTransition.SET_PASSWORD;
import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocParts.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.ACCOUNTS;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedReasons.FAST_LANE_CLOSED;
import static io.github.graphmaquina.fixtures.StepTexts.described;
import static io.github.graphmaquina.runtime.GivenReasons.ADDRESS_UNVERIFIABLE;
import static io.github.graphmaquina.runtime.GivenReasons.VERIFIER_SILENT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.AutomaticStep;
import io.github.graphmaquina.api.CallOrigin;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.OutcomeStatus;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.error.CommitFailedException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UnhandledFailureException;
import io.github.graphmaquina.fixtures.Account;
import io.github.graphmaquina.fixtures.AccountGraphs.AddressFailures;
import io.github.graphmaquina.fixtures.AccountGraphs.AddressVerifier;
import io.github.graphmaquina.fixtures.AccountStatus;
import io.github.graphmaquina.fixtures.AccountTransition;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.GuardProbe;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.HookName;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * What stops a chain of automatic attempts, and how: an attempt that fails, after or before it wrote, is an
 * {@code AutomaticStep.Aborted} that ends its chain, and never reaches the caller of the call that committed first; a
 * failure of that call itself, a hook that throws or a failure route that does not continue, runs no chain; an Error
 * propagates unchanged. The account fixture and a doc pipeline, whose hooks, setter and partner cascade the test
 * makes fail, show each case.
 */
class AutomaticChainFailureTest {

    private final AddressVerifier verifier = new AddressVerifier();
    private final StateMachine<Account, AccountStatus, AccountTransition> accounts = machine(onboarding(verifier));

    private static final HookName SUBMIT_HOOK = new HookName("submit");
    private static final HookName PUBLISH_HOOK = new HookName("publish");

    /** One run of a hook of the pipeline, for {@code doc}. */
    private record HookRun(HookName hook, Doc doc) { }

    /** The hooks the pipeline ran, the one that threw included. */
    private final List<HookRun> hooks = new ArrayList<>();
    /** The run of the pipeline's hook that throws, if any. */
    private Optional<HookRun> failingHook = Optional.empty();
    /** The doc whose setter throws, if any. */
    private Optional<Doc> failingSetter = Optional.empty();
    /** The doc that PUBLISH of any other doc cascades SUBMIT into, if any. */
    private Optional<Doc> partner = Optional.empty();
    /** The doc that watches the pipeline from DRAFT, and discards itself once a doc reaches PUBLISHED. */
    private final Doc watcher = new Doc("watcher", DRAFT);

    /** An account in {@code status} whose personal info and address are complete. */
    private static Account complete(AccountStatus status) {
        Account account = new Account(1, status);
        account.setInfoComplete(true);
        account.setAddressComplete(true);
        return account;
    }

    /**
     * The doc pipeline: DRAFT -SUBMIT-> REVIEW, manual, with the hook submit; REVIEW -PUBLISH-> PUBLISHED, automatic,
     * whose action cascades SUBMIT into the {@link #partner}, with the hook publish; PUBLISHED
     * -ARCHIVE-> ARCHIVED, automatic; and DRAFT -DISCARD-> ARCHIVED, manual. The {@link #watcher} watches the docs
     * from DRAFT and discards itself once a doc moved to PUBLISHED.
     */
    private MachineRegistry pipeline() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).afterCommit(SUBMIT_HOOK, (Doc doc) -> hook(SUBMIT_HOOK, doc))
                    .endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).automatic()
                    .action(PUBLISH_ACTION,
                            (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> publish(ctx))
                    .afterCommit(PUBLISH_HOOK, (Doc doc) -> hook(PUBLISH_HOOK, doc)).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).automatic().endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).endTransition()
                .watch(DRAFT, DOCS, (Doc doc) -> List.of(doc),
                        (Doc moved) -> moved.status() == PUBLISHED ? Optional.of(watcher) : Optional.<Doc>empty())
                    .when(new ConditionName("published"), (Doc doc, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true)
                        .execute(DISCARD)
                    .endWatch()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Doc::status, (Doc doc, DocStatus status) -> {
                    if (failingSetter.equals(Optional.of(doc))) {
                        throw new IllegalStateException("the store is down");
                    }
                    doc.setStatus(status);
                }).identity(Doc::id))
                .build();
    }

    private void hook(HookName hook, Doc doc) {
        HookRun run = new HookRun(hook, doc);
        hooks.add(run);
        if (failingHook.equals(Optional.of(run))) {
            throw new IllegalStateException("the index is down");
        }
    }

    private ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> ctx) {
        if (partner.isPresent() && ctx.entity() != partner.get()) {
            ctx.cascade(DOCS, partner.get(), SUBMIT);
        }
        return ActionOutcome.ok();
    }

    /** A failure that no route takes, in a step, ends the chain as Aborted: the call that committed returns. */
    @Test
    void anUnhandledFailureInAStepIsAbortedNotThrown() {
        verifier.behaviour = (Account target) -> ActionOutcome.failed(VERIFIER_SILENT);
        Account account = complete(NEW);
        Outcome<Account, AccountStatus, AccountTransition> outcome = accounts.execute(account, SET_PASSWORD);
        assertEquals(OutcomeCode.APPLIED, outcome.code());
        assertEquals(List.of("Done APPLIED COMPLETE_INFO INFO_SET", "Aborted UnhandledFailureException"),
                described(outcome.automaticSteps()));
        AutomaticStep.Aborted aborted = assertInstanceOf(AutomaticStep.Aborted.class, outcome.automaticSteps().get(1));
        assertEquals(ACCOUNTS, aborted.key());
        assertSame(account, aborted.entity());
        UnhandledFailureException cause = assertInstanceOf(UnhandledFailureException.class, aborted.cause());
        assertEquals(CallOrigin.AUTOMATIC_STEP, cause.call().origin());
        assertEquals(StatesWritten.NONE, cause.statesWritten());
        assertEquals(INFO_SET, account.status());
    }

    /**
     * A hook of a step that throws ends the chain with what the step wrote: the attempt dispatches no watch and runs
     * no chain, and no later attempt follows; without that throw, the same step makes the watcher react and the chain
     * go on.
     */
    @Test
    void aHookThatThrowsInAStepStopsTheChainWithStatesWritten() {
        Doc doc = new Doc(1, DRAFT);
        failingHook = Optional.of(new HookRun(PUBLISH_HOOK, doc));
        Doc control = new Doc(2, DRAFT);
        try (MachineRegistry docs = pipeline()) {
            Outcome<Doc, DocStatus, DocTransition> outcome = docs.of(DOCS).execute(doc, SUBMIT);
            assertEquals(List.of("Aborted AfterCommitException"), described(outcome.automaticSteps()));
            AutomaticStep.Aborted aborted = (AutomaticStep.Aborted) outcome.automaticSteps().get(0);
            AfterCommitException cause = assertInstanceOf(AfterCommitException.class, aborted.cause());
            assertEquals(List.of(StatesWritten.ALL, PUBLISH_HOOK),
                    List.of(cause.statesWritten(), cause.hook()));
            assertEquals(List.of(PUBLISHED, DRAFT), List.of(doc.status(), watcher.status()));
            assertEquals(List.of(), outcome.reactions());
            Outcome<Doc, DocStatus, DocTransition> controlled = docs.of(DOCS).execute(control, SUBMIT);
            assertEquals(List.of("Done APPLIED PUBLISH PUBLISHED", "Done APPLIED ARCHIVE ARCHIVED"),
                    described(controlled.automaticSteps()));
        }
        assertEquals(List.of(new HookRun(SUBMIT_HOOK, doc), new HookRun(PUBLISH_HOOK, doc),
                new HookRun(SUBMIT_HOOK, control), new HookRun(PUBLISH_HOOK, control)), hooks);
        assertEquals(List.of(ARCHIVED, ARCHIVED), List.of(control.status(), watcher.status()));
    }

    /** A hook of the application's own call that throws throws to it, as before: the commit chains nothing. */
    @Test
    void aHookThatThrowsInTheApplicationCallRunsNoChain() {
        Doc doc = new Doc(1, DRAFT);
        failingHook = Optional.of(new HookRun(SUBMIT_HOOK, doc));
        try (MachineRegistry docs = pipeline()) {
            AfterCommitException error = assertThrows(AfterCommitException.class,
                    () -> docs.of(DOCS).execute(doc, SUBMIT));
            assertEquals(SUBMIT_HOOK, error.hook());
        }
        assertEquals(List.of(new HookRun(SUBMIT_HOOK, doc)), hooks);
        assertEquals(REVIEW, doc.status());
    }

    /** A setter that throws once a step wrote another entity ends the chain with the states partially written. */
    @Test
    void aSetterThatFailsMidwayIsAbortedWithPartialStates() {
        Doc other = new Doc(11, DRAFT);
        partner = Optional.of(other);
        failingSetter = Optional.of(other);
        Doc doc = new Doc(1, DRAFT);
        try (MachineRegistry docs = pipeline()) {
            Outcome<Doc, DocStatus, DocTransition> outcome = docs.of(DOCS).execute(doc, SUBMIT);
            assertEquals(List.of("Aborted CommitFailedException"), described(outcome.automaticSteps()));
            CommitFailedException cause = assertInstanceOf(CommitFailedException.class,
                    ((AutomaticStep.Aborted) outcome.automaticSteps().get(0)).cause());
            assertEquals(StatesWritten.PARTIAL, cause.statesWritten());
        }
        assertEquals(List.of(PUBLISHED, DRAFT), List.of(doc.status(), other.status()));
        assertEquals(List.of(new HookRun(SUBMIT_HOOK, doc)), hooks);
    }

    /** A call of the application whose failure takes a route that does not continue chains nothing. */
    @Test
    void anApplicationCallFailedByAStoppingRouteRunsNoChain() {
        verifier.behaviour = (Account target) ->
                ActionOutcome.failed(AddressFailures.Unverifiable.class, ADDRESS_UNVERIFIABLE);
        Account account = complete(INFO_SET);
        Outcome<Account, AccountStatus, AccountTransition> outcome = accounts.execute(account, COMPLETE_ADDRESS);
        assertEquals(OutcomeCode.FAILURE_ROUTED, outcome.code());
        assertEquals(List.of(), outcome.automaticSteps());
        assertEquals(FLAGGED, account.status());
    }

    /**
     * A guard that throws on the second candidate of a lane aborts the step as it aborts an execute, in GUARD: the
     * lane stays where it was and the chain stops.
     */
    @Test
    void aGuardThatThrowsOnTheSecondCandidateAbortsTheStep() {
        GuardProbe<AdvanceTest.Lane, AdvanceTest.LaneStatus, AdvanceTest.LaneTransition> fast = new GuardProbe<>();
        fast.verdict = (GuardContext<AdvanceTest.Lane, AdvanceTest.LaneStatus, AdvanceTest.LaneTransition> ctx) ->
                GuardResult.reject(FAST_LANE_CLOSED);
        GuardProbe<AdvanceTest.Lane, AdvanceTest.LaneStatus, AdvanceTest.LaneTransition> slow = new GuardProbe<>();
        slow.verdict = (GuardContext<AdvanceTest.Lane, AdvanceTest.LaneStatus, AdvanceTest.LaneTransition> ctx) -> {
            throw new IllegalStateException("the slow lane cannot tell");
        };
        AdvanceTest.Lane lane = new AdvanceTest.Lane(1, AdvanceTest.LaneStatus.WAITING);
        Outcome<AdvanceTest.Lane, AdvanceTest.LaneStatus, AdvanceTest.LaneTransition> outcome =
                AdvanceTest.lanes(fast, slow).execute(lane, AdvanceTest.LaneTransition.PREPARE);
        assertEquals(List.of("Aborted TransitionAbortedException"), described(outcome.automaticSteps()));
        assertSame(outcome.automaticSteps().get(0), outcome.automaticAbort().orElseThrow());
        TransitionAbortedException cause = assertInstanceOf(TransitionAbortedException.class,
                ((AutomaticStep.Aborted) outcome.automaticSteps().get(0)).cause());
        assertEquals(List.of(CallPhase.GUARD, Optional.of(AdvanceTest.LaneTransition.GO_SLOW)),
                List.of(cause.phase(), cause.transition()));
        assertInstanceOf(IllegalStateException.class, cause.getCause());
        assertEquals(List.of(1, 1), List.of(fast.calls, slow.calls));
        assertEquals(AdvanceTest.LaneStatus.READY, lane.status());
    }

    /**
     * An Error in a step propagates unchanged to the caller of the call whose commit chained it; the observers hear
     * that call fail in AUTOMATIC_STEPS, with every state written.
     */
    @Test
    void anErrorPropagatesUnchanged() {
        AssertionError crash = new AssertionError("the verifier crashed");
        verifier.behaviour = (Account target) -> {
            throw crash;
        };
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        Account account = complete(NEW);
        try (MachineRegistry registry = AutomaticChainTest.observed(verifier, recorder)) {
            assertSame(crash, assertThrows(AssertionError.class,
                    () -> registry.of(ACCOUNTS).execute(account, SET_PASSWORD)));
        }
        AskedCall password = AskedCall.execute(ACCOUNTS, SET_PASSWORD);
        AskedCall step = AskedCall.automaticStep(ACCOUNTS);
        assertEquals(List.of(password.started(),
                step.started(), step.completed(OutcomeStatus.APPLIED),
                step.started(),
                step.failed(CallPhase.ACTION, StatesWritten.NONE, AssertionError.class),
                password.failed(CallPhase.AUTOMATIC_STEPS, StatesWritten.ALL, AssertionError.class)),
                recorder.events);
        assertEquals(INFO_SET, account.status());
    }
}
