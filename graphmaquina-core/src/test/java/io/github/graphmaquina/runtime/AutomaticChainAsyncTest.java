package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.StepTexts.described;
import static io.github.graphmaquina.runtime.GivenReasons.ADDRESS_UNVERIFIABLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.AutomaticStep;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Account;
import io.github.graphmaquina.fixtures.AccountGraphs;
import io.github.graphmaquina.fixtures.AccountGraphs.AddressFailures;
import io.github.graphmaquina.fixtures.AccountGraphs.AddressVerifier;
import io.github.graphmaquina.fixtures.AccountStatus;
import io.github.graphmaquina.fixtures.AccountTransition;
import io.github.graphmaquina.name.ActionName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;
import java.util.function.IntFunction;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * An automatic attempt is a root call of its own, so it waits for an asynchronous action under a deadline of its own,
 * counted from its start from the machine's asyncTimeout, as a watch reaction does: a chain may take longer than one
 * deadline, and an attempt whose wait runs out aborts alone, the steps before it staying applied. A chain runs on the
 * thread of the call whose commit triggered it, so a call that a hook runs on another thread, through async(), is not
 * nested in that commit's post-commit.
 */
class AutomaticChainAsyncTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        RUNNING_POLICY("a runner runs"),
        RUNNER_STARTS("a runner starts");

        private final String text;
    }

    /** The legs of a relay, from the start S0 to the finish S4. */
    enum Leg { S0, S1, S2, S3, S4 }

    /** RUN_n leads from the leg before to Sn. */
    enum Run { RUN_1, RUN_2, RUN_3, RUN_4 }

    static final MachineKey<Runner, Leg, Run> RUNNERS = MachineKey.of(Runner.class, Leg.class, Run.class);

    /** A runner: an id and the leg it stands on. */
    @Getter
    static final class Runner {

        private final String id;
        private Leg leg = Leg.S0;

        /** Identified by its number, which the id writes after {@code r}. */
        Runner(int number) {
            this.id = "r" + number;
        }

        void setLeg(Leg leg) { this.leg = leg; }
    }

    private final ExecutorService virtual = Executors.newVirtualThreadPerTaskExecutor();

    /** The stage the action of RUN_n returns, given n. */
    private IntFunction<CompletableFuture<ActionOutcome>> stage =
            (int run) -> CompletableFuture.completedFuture(ActionOutcome.ok());

    /** The onboarding whose SET_PASSWORD hook advances the account through async() and waits for it. */
    private StateMachine<Account, AccountStatus, AccountTransition> accounts;

    @AfterEach
    void closeTheExecutor() {
        virtual.shutdownNow();
    }

    /**
     * The relay under {@code asyncTimeout}: RUN_1 from S0 is manual and synchronous, and RUN_2 to RUN_4 are automatic,
     * each with an asynchronous action that returns what {@link #stage} gives for its number.
     */
    private StateMachine<Runner, Leg, Run> relay(Duration asyncTimeout) {
        GraphDefinition<Runner, Leg, Run> graph = StateGraph.define(RUNNERS).initial(Leg.S0).terminal(Leg.S4)
                .statePolicy(Leg.S0, Reason.RUNNER_STARTS).statePolicy(Leg.S1, Reason.RUNNING_POLICY)
                .statePolicy(Leg.S2, Reason.RUNNING_POLICY).statePolicy(Leg.S3, Reason.RUNNING_POLICY)
                .transition(Run.RUN_1, Leg.S0, Leg.S1).endTransition()
                .transition(Run.RUN_2, Leg.S1, Leg.S2).automatic()
                    .asyncAction(new ActionName("run2"), (TransitionContext<Runner, Leg, Run> ctx) -> stage.apply(2))
                    .endTransition()
                .transition(Run.RUN_3, Leg.S2, Leg.S3).automatic()
                    .asyncAction(new ActionName("run3"), (TransitionContext<Runner, Leg, Run> ctx) -> stage.apply(3))
                    .endTransition()
                .transition(Run.RUN_4, Leg.S3, Leg.S4).automatic()
                    .asyncAction(new ActionName("run4"), (TransitionContext<Runner, Leg, Run> ctx) -> stage.apply(4))
                    .endTransition()
                .build();
        return StateMachines.from(graph).state(Runner::leg, Runner::setLeg).identity(Runner::id)
                .asyncTimeout(asyncTimeout).build();
    }

    /** A stage that completes OK on another thread once {@code millis} passed. */
    private CompletableFuture<ActionOutcome> after(long millis) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ActionOutcome.ok();
        }, virtual);
    }

    /**
     * Three attempts of 250 ms each under an asyncTimeout of 600 ms: the chain takes longer than one deadline, and
     * every attempt applies, because each one's deadline starts with it.
     */
    @Test
    void eachAttemptGetsItsOwnDeadline() {
        stage = (int run) -> after(250);
        Runner runner = new Runner(1);
        long start = System.nanoTime();
        Outcome<Runner, Leg, Run> outcome = relay(Duration.ofMillis(600)).execute(runner, Run.RUN_1);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(List.of("Done APPLIED RUN_2 S2", "Done APPLIED RUN_3 S3", "Done APPLIED RUN_4 S4"),
                described(outcome.automaticSteps()));
        assertTrue(elapsedMillis > 600, "took " + elapsedMillis + " ms");
        assertEquals(Leg.S4, runner.leg());
    }

    /**
     * The second attempt waits on a stage that never completes: once its own deadline passed it aborts, before its
     * commit, so the runner stays where the first attempt left it and the chain stops there.
     */
    @Test
    void aTimedOutAttemptIsAbortedAndEarlierStepsStay() {
        CompletableFuture<ActionOutcome> never = new CompletableFuture<>();
        stage = (int run) -> run == 3 ? never : CompletableFuture.completedFuture(ActionOutcome.ok());
        Runner runner = new Runner(1);
        Outcome<Runner, Leg, Run> outcome = relay(Duration.ofMillis(300)).execute(runner, Run.RUN_1);
        assertEquals(List.of("Done APPLIED RUN_2 S2", "Aborted TransitionAbortedException"),
                described(outcome.automaticSteps()));
        AutomaticStep.Aborted aborted = outcome.automaticAbort().orElseThrow();
        assertSame(outcome.automaticSteps().get(1), aborted);
        TransitionAbortedException cause = assertInstanceOf(TransitionAbortedException.class, aborted.cause());
        assertInstanceOf(TimeoutException.class, cause.getCause());
        assertEquals(Leg.S2, runner.leg());
    }

    /**
     * The hook of SET_PASSWORD advances the account through async() and joins it. That advance runs on the executor's
     * thread, so it is not nested in the post-commit of SET_PASSWORD: its chain verifies the address, fails and takes
     * the route to FLAGGED, which stops the chain. Back on the calling thread, nothing reported the account to the
     * commit of SET_PASSWORD, which chains it from PASSWORD_SET, the state its log left it in: its attempt reads the
     * live state, FLAGGED, and runs REQUEST_REVIEW to REVIEW, past the route that stopped the other chain.
     */
    @Test
    void aCallAHookRunsOnAnotherThreadIsNotNested() {
        AddressVerifier unverifiable = new AddressVerifier();
        unverifiable.behaviour = (Account target) ->
                ActionOutcome.failed(AddressFailures.Unverifiable.class, ADDRESS_UNVERIFIABLE);
        List<Outcome<Account, AccountStatus, AccountTransition>> hooked = new ArrayList<>();
        accounts = AccountGraphs.machine(AccountGraphs.onboarding(unverifiable,
                (Account account) -> hooked.add(accounts.async().advance(account).join())));
        Account account = new Account(1, AccountStatus.NEW);
        account.setInfoComplete(true);
        account.setAddressComplete(true);
        Outcome<Account, AccountStatus, AccountTransition> outcome =
                accounts.execute(account, AccountTransition.SET_PASSWORD);
        assertEquals(List.of(OutcomeCode.APPLIED, Optional.of(AccountTransition.COMPLETE_INFO)),
                List.of(hooked.get(0).code(), hooked.get(0).requestedTransition()));
        assertEquals(List.of("Done FAILURE_ROUTED COMPLETE_ADDRESS FLAGGED"),
                described(hooked.get(0).automaticSteps()));
        assertEquals(List.of("Done APPLIED REQUEST_REVIEW REVIEW"), described(outcome.automaticSteps()));
        assertEquals(AccountStatus.REVIEW, account.status());
    }
}
