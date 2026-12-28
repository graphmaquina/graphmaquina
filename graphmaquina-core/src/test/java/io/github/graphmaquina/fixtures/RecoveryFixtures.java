package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.AsyncTransitionAction;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionRecord;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.runtime.StateMachines;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The shared fixture of the typed-recovery tests: the publication machine every example graph is built on. PUBLISH
 * leaves READY towards PUBLISHED and is configured entirely by each test, which declares its action and every recovery
 * rule, failsOn and onFailure it needs. The rest of the graph is fixed: SCHEDULE_RETRY, RECORD_REJECTION and
 * MARK_INTEGRATION_FAILED leave READY, RETRY returns to READY, and CLOSE ends both failure states.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class RecoveryFixtures {

    /** The reasons of the policies of the machine of this fixture. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        PUBLISH_THE_TICKET("publish the ticket"),
        RETRY_THE_PUBLICATION_EXPLICITLY("retry the publication explicitly"),
        CLOSE_THE_REJECTED_TICKET("close the rejected ticket"),
        CLOSE_AFTER_MANUAL_REVIEW("close after manual review");

        private final String text;
    }

    /** States of the publication machine. */
    public enum TicketState { READY, PUBLISHED, RETRY_PENDING, REJECTED_BY_PROVIDER, INTEGRATION_FAILED, CLOSED }

    /** Catalogue of transition identifiers. */
    public enum TicketChange { PUBLISH, SCHEDULE_RETRY, RECORD_REJECTION, MARK_INTEGRATION_FAILED, RETRY, CLOSE }

    /** The failure kinds a publication adapter reports. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    public static final class PublicationFailures {
        /** The provider could not take the publication now. */
        public record Unavailable() implements FailureKind { }

        /** The provider refused the content. */
        public record Rejected() implements FailureKind { }
    }

    /** Thrown by an adapter when the provider is temporarily unavailable. */
    public static final class ServiceUnavailableException extends RuntimeException {
        public ServiceUnavailableException(String message) {
            super(message);
        }
    }

    /** Thrown by an adapter when the provider rejects the request. */
    public static final class ProviderRejectedException extends RuntimeException {
        public ProviderRejectedException(String message) {
            super(message);
        }
    }

    /** Thrown by an adapter when the provider's response cannot be read. */
    public static final class InvalidResponseException extends RuntimeException {
        public InvalidResponseException(String message) {
            super(message);
        }
    }

    /** The entity: its state, how many times the engine wrote that state, and the log its actions append to. */
    @RequiredArgsConstructor
    public static final class Ticket {
        public final String id;
        public TicketState state = TicketState.READY;
        public int stateWrites;
        public final List<String> calls = new ArrayList<>();

        /** Identified by its number, which the id writes after {@code T-}. */
        public Ticket(int number) {
            this("T-" + number);
        }
    }

    public static final MachineKey<Ticket, TicketState, TicketChange> KEY =
            MachineKey.of(Ticket.class, TicketState.class, TicketChange.class);

    /** The name of the action of PUBLISH. */
    public static final ActionName PUBLISH_ACTION = CallbackNames.PUBLISH;

    /** What a returned failure of the kind Unavailable says. */
    public static final String PROVIDER_BUSY = "provider busy";

    /** The states of the publication graph, each with its policy, and no edge yet. */
    public static GraphBuilder<Ticket, TicketState, TicketChange> states() {
        return StateGraph.define(KEY)
                .initial(TicketState.READY).terminal(TicketState.PUBLISHED).terminal(TicketState.CLOSED)
                .allowsCycle(TicketState.READY)
                .statePolicy(TicketState.READY, Reason.PUBLISH_THE_TICKET)
                .statePolicy(TicketState.RETRY_PENDING, Reason.RETRY_THE_PUBLICATION_EXPLICITLY)
                .statePolicy(TicketState.REJECTED_BY_PROVIDER, Reason.CLOSE_THE_REJECTED_TICKET)
                .statePolicy(TicketState.INTEGRATION_FAILED, Reason.CLOSE_AFTER_MANUAL_REVIEW);
    }

    /**
     * The publication graph with PUBLISH configured by {@code publish}, which declares the action and every rule,
     * failsOn and onFailure the test needs; the fixture adds nothing to PUBLISH.
     */
    public static GraphDefinition<Ticket, TicketState, TicketChange> graph(
            UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> publish) {
        return publish.apply(states().transition(TicketChange.PUBLISH, TicketState.READY, TicketState.PUBLISHED))
                .endTransition()
                .transition(TicketChange.SCHEDULE_RETRY, TicketState.READY, TicketState.RETRY_PENDING).endTransition()
                .transition(TicketChange.RECORD_REJECTION, TicketState.READY, TicketState.REJECTED_BY_PROVIDER)
                        .endTransition()
                .transition(TicketChange.MARK_INTEGRATION_FAILED, TicketState.READY, TicketState.INTEGRATION_FAILED)
                        .endTransition()
                .transition(TicketChange.RETRY, TicketState.RETRY_PENDING, TicketState.READY).endTransition()
                .transition(TicketChange.CLOSE, TicketState.REJECTED_BY_PROVIDER, TicketState.CLOSED).endTransition()
                .transition(TicketChange.CLOSE, TicketState.INTEGRATION_FAILED, TicketState.CLOSED).endTransition()
                .build();
    }

    /**
     * The rules of the example graph on top of a PUBLISH that already has its action: two recover rules, the
     * failsOn of the invalid response and the fallback.
     */
    public static TransitionBuilder<Ticket, TicketState, TicketChange> exampleRules(
            TransitionBuilder<Ticket, TicketState, TicketChange> withAction) {
        return withAction
                .recover(PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                        ServiceUnavailableException.class)
                .recover(PublicationFailures.Rejected.class, TicketChange.RECORD_REJECTION,
                        ProviderRejectedException.class)
                .failsOn(InvalidResponseException.class)
                .onFailure(TicketChange.MARK_INTEGRATION_FAILED);
    }

    /** The example graph with a synchronous PUBLISH action named "publish". */
    public static GraphDefinition<Ticket, TicketState, TicketChange> exampleGraph(
            TransitionAction<Ticket, TicketState, TicketChange> action) {
        return graph((TransitionBuilder<Ticket, TicketState, TicketChange> publish) ->
                exampleRules(publish.action(PUBLISH_ACTION, action)));
    }

    /** The example graph with an asynchronous PUBLISH action named "publish". */
    public static GraphDefinition<Ticket, TicketState, TicketChange> exampleAsyncGraph(
            AsyncTransitionAction<Ticket, TicketState, TicketChange> action) {
        return graph((TransitionBuilder<Ticket, TicketState, TicketChange> publish) ->
                exampleRules(publish.asyncAction(PUBLISH_ACTION, action)));
    }

    /**
     * PUBLISH with the rules of the example graph and a synchronous action that logs "publish" and returns a failure
     * of the kind Unavailable, whose rule selects SCHEDULE_RETRY.
     */
    public static UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> unavailable() {
        return (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> exampleRules(
                publish.action(PUBLISH_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                    ctx.entity().calls.add(PUBLISH_ACTION.value());
                    return ActionOutcome.failed(PublicationFailures.Unavailable.class, PROVIDER_BUSY);
                }));
    }

    /** A standalone machine over {@code graph}; its setter counts every state write in {@link Ticket#stateWrites}. */
    public static StateMachine<Ticket, TicketState, TicketChange> machine(
            GraphDefinition<Ticket, TicketState, TicketChange> graph) {
        return StateMachines.from(graph)
                .state((Ticket ticket) -> ticket.state, (Ticket ticket, TicketState state) -> {
                    ticket.state = state;
                    ticket.stateWrites++;
                })
                .identity((Ticket ticket) -> ticket.id)
                .asyncTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** Each hop the outcome committed, as {@code FROM -ID-> TO KIND action at depth N}. */
    public static List<String> hops(Outcome<?, ?, ?> outcome) {
        List<String> hops = new ArrayList<>();
        for (TransitionRecord<?, ?, ?> record : outcome.records()) {
            hops.add(record.from() + " -" + record.transition() + "-> " + record.to() + " " + record.kind() + " "
                    + record.action().map(ActionName::value).orElse("no action") + " at depth " + record.depth());
        }
        return hops;
    }
}
