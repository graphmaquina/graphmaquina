package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.fixtures.RecoveryFixtures.PublicationFailures;
import io.github.graphmaquina.fixtures.RecoveryFixtures;
import io.github.graphmaquina.fixtures.RecoveryFixtures.Ticket;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketChange;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketState;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.CallbackName;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * What the typed-recovery tests of this package share about the publication machine of {@link RecoveryFixtures}: the
 * names of its actions, which an action also logs on its ticket, what its failures say, and the graphs the tests shape.
 */
final class Publications {

    static final ActionName PUBLISH_ACTION = new ActionName("publish");
    static final ActionName RETRY_ACTION = new ActionName("schedule retry");
    static final ActionName REJECTION_ACTION = new ActionName("record rejection");
    static final ActionName INTEGRATION_FAILED_ACTION = new ActionName("mark integration failed");

    /** What a returned failure of the kind Unavailable says. */
    static final String PROVIDER_BUSY = "provider busy";
    /** What a thrown failure that a rule of the kind Unavailable lists says. */
    static final String PROVIDER_DOWN = "provider down";
    /** What a failure of the kind Rejected says, returned or thrown. */
    static final String CONTENT_REFUSED = "content refused";
    /** What an InvalidResponseException says. */
    static final String GARBLED_BODY = "garbled body";
    /** What a SocketTimeoutException says. */
    static final String READ_TIMED_OUT = "read timed out";
    /** What an IOException says. */
    static final String CONNECTION_RESET = "connection reset";

    private Publications() { }

    /** What an entity holds in its calls once {@code callbacks} logged their names, in that order. */
    static List<String> logged(CallbackName... callbacks) {
        return Stream.of(callbacks).map(CallbackName::value).toList();
    }

    /** The state of {@code ticket} and how many times the engine wrote it. */
    static String writtenTicket(Ticket ticket) {
        return "ticket " + ticket.state + " after " + ticket.stateWrites + " write(s)";
    }

    /**
     * PUBLISH over IllegalStateException, declared in a recovery rule to SCHEDULE_RETRY or in failsOn; either way
     * with an onFailure. The keys are the scenario names.
     */
    static Map<String, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> overIllegalState() {
        Map<String, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> configurations =
                new LinkedHashMap<>();
        configurations.put("rule", (TransitionBuilder<Ticket, TicketState, TicketChange> publish) ->
                publish.recover(PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                        IllegalStateException.class).onFailure(TicketChange.MARK_INTEGRATION_FAILED));
        configurations.put("failsOn", (TransitionBuilder<Ticket, TicketState, TicketChange> publish) ->
                publish.failsOn(IllegalStateException.class).onFailure(TicketChange.MARK_INTEGRATION_FAILED));
        return configurations;
    }

    /** The simple name of the failure kind of {@code failed}, or {@code none}. */
    static String kindOf(Outcome.Failed<?, ?, ?> failed) {
        return failed.failureKind().map(Class::getSimpleName).orElse("none");
    }

    /** The states of the publication graph, each with its policy, and no edge yet. */
    static GraphBuilder<Ticket, TicketState, TicketChange> states() {
        return StateGraph.define(RecoveryFixtures.KEY)
                .initial(TicketState.READY).terminal(TicketState.PUBLISHED).terminal(TicketState.CLOSED)
                .allowsCycle(TicketState.READY)
                .statePolicy(TicketState.READY, "publish the ticket")
                .statePolicy(TicketState.RETRY_PENDING, "retry the publication explicitly")
                .statePolicy(TicketState.REJECTED_BY_PROVIDER, "close the rejected ticket")
                .statePolicy(TicketState.INTEGRATION_FAILED, "close after manual review");
    }

    /**
     * The publication graph of {@link RecoveryFixtures#graph} with an action on every recovery edge: PUBLISH is
     * configured by {@code publish} and SCHEDULE_RETRY by {@code retry}, while RECORD_REJECTION and
     * MARK_INTEGRATION_FAILED run the action that {@code recording} answers for their name.
     */
    static GraphDefinition<Ticket, TicketState, TicketChange> tickets(
            UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> publish,
            UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> retry,
            Function<ActionName, TransitionAction<Ticket, TicketState, TicketChange>> recording) {
        GraphBuilder<Ticket, TicketState, TicketChange> published =
                publish.apply(states().transition(TicketChange.PUBLISH, TicketState.READY, TicketState.PUBLISHED))
                        .endTransition();
        return retry.apply(published.transition(TicketChange.SCHEDULE_RETRY, TicketState.READY,
                        TicketState.RETRY_PENDING))
                .endTransition()
                .transition(TicketChange.RECORD_REJECTION, TicketState.READY, TicketState.REJECTED_BY_PROVIDER)
                    .action(REJECTION_ACTION.value(), recording.apply(REJECTION_ACTION)).endTransition()
                .transition(TicketChange.MARK_INTEGRATION_FAILED, TicketState.READY, TicketState.INTEGRATION_FAILED)
                    .action(INTEGRATION_FAILED_ACTION.value(), recording.apply(INTEGRATION_FAILED_ACTION))
                    .endTransition()
                .transition(TicketChange.RETRY, TicketState.RETRY_PENDING, TicketState.READY).endTransition()
                .transition(TicketChange.CLOSE, TicketState.REJECTED_BY_PROVIDER, TicketState.CLOSED).endTransition()
                .transition(TicketChange.CLOSE, TicketState.INTEGRATION_FAILED, TicketState.CLOSED).endTransition()
                .build();
    }
}
